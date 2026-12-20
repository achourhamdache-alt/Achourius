package com.example

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.core.net.toUri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AchouriusDatabase
import com.example.data.local.BackupManager
import com.example.data.local.DataVaultManager
import com.example.data.local.DownloadRecordEntity
import com.example.data.local.DownloadRepository
import com.example.data.local.UserPreferencesRepository
import com.example.model.DownloadPriority
import com.example.model.DownloadStatus
import com.example.model.ExtractedMedia
import com.example.model.MediaVariant
import com.example.model.PlatformType
import com.example.ui.HistoryFilter
import com.example.ui.screens.HistoryScreen
import com.example.ui.theme.AchouriusTheme
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DownloadQueueAndHistoryManagementTest {

  @get:Rule val composeRule = createComposeRule()

  private lateinit var context: Context
  private lateinit var db: AchouriusDatabase
  private lateinit var repository: DownloadRepository

  @Before
  fun setup() {
    context = ApplicationProvider.getApplicationContext()
    db =
      Room.inMemoryDatabaseBuilder(context, AchouriusDatabase::class.java)
        .allowMainThreadQueries()
        .build()
    repository =
      DownloadRepository(
        dao = db.downloadRecordDao(),
        backupManager = BackupManager(),
        playlistDao = db.playlistDao(),
        database = db,
        vaultManager = DataVaultManager(context),
        preferencesRepository = UserPreferencesRepository(context),
      )
  }

  @After
  fun teardown() {
    db.close()
  }

  @Test
  fun `persists custom order across global and filtered moves and schedules queue by priority then order`() =
    runTest {
      val idA =
        repository.insertOrCreateRecord(
          DownloadRecordEntity(
            originalUrl = "https://youtu.be/aaa",
            platform = PlatformType.YOUTUBE.name,
            title = "Alpha",
            mediaUrl = "https://cdn.example.com/a.mp4",
            status = DownloadStatus.QUEUED.name,
            priority = DownloadPriority.NORMAL.level,
            createdAt = 100L,
            updatedAt = 100L,
          )
        )
      val idB =
        repository.insertOrCreateRecord(
          DownloadRecordEntity(
            originalUrl = "https://youtu.be/bbb",
            platform = PlatformType.YOUTUBE.name,
            title = "Bravo",
            mediaUrl = "https://cdn.example.com/b.mp4",
            status = DownloadStatus.QUEUED.name,
            priority = DownloadPriority.NORMAL.level,
            createdAt = 200L,
            updatedAt = 200L,
          )
        )
      val idC =
        repository.insertOrCreateRecord(
          DownloadRecordEntity(
            originalUrl = "https://youtu.be/ccc",
            platform = PlatformType.YOUTUBE.name,
            title = "Charlie",
            mediaUrl = "https://cdn.example.com/c.mp4",
            status = DownloadStatus.QUEUED.name,
            priority = DownloadPriority.NORMAL.level,
            createdAt = 300L,
            updatedAt = 300L,
          )
        )

      // Newest inserts land at the top: [Charlie, Bravo, Alpha]
      assertEquals(listOf(idC, idB, idA), repository.allRecords.first().map { it.id })

      // Move Alpha up one step -> [Charlie, Alpha, Bravo]
      assertTrue(repository.moveRecordStep(idA, -1, listOf(idC, idB, idA)))
      assertEquals(listOf(idC, idA, idB), repository.allRecords.first().map { it.id })

      // Drag-and-drop full custom order -> [Bravo, Charlie, Alpha]
      repository.persistCustomOrder(listOf(idB, idC, idA))
      assertEquals(listOf(idB, idC, idA), repository.allRecords.first().map { it.id })

      // Filtered subset move [Bravo, Alpha] -> swap to [Alpha, Bravo] keeps Charlie in slot 1
      repository.persistCustomOrder(listOf(idA, idB))
      assertEquals(listOf(idA, idC, idB), repository.allRecords.first().map { it.id })

      // Priority scheduling: set Bravo HIGH and Charlie URGENT -> queue order is [Charlie, Bravo, Alpha]
      repository.updatePriority(idB, DownloadPriority.HIGH)
      repository.updatePriorityBulk(listOf(idC), DownloadPriority.URGENT)
      val queueOrder = repository.getQueuedRecordsByPriorityAndOrder().map { it.id }
      assertEquals(listOf(idC, idB, idA), queueOrder)
    }

  @Test
  fun `saves analyzed links separately and preserves original links when local file is deleted`() =
    runTest {
      val media =
        ExtractedMedia(
          originalUrl = "https://x.com/studio/status/12345",
          canonicalUrl = "https://x.com/studio/status/12345",
          platform = PlatformType.X_TWITTER,
          title = "Clip Analysé",
          description = "Description complète à conserver",
          author = "@studio",
          variants =
            listOf(
              MediaVariant(
                id = "v1",
                label = "720p",
                quality = "720p",
                mimeType = "video/mp4",
                extension = "mp4",
                url = "https://video.twimg.com/clip.mp4",
              )
            ),
        )
      val analyzedId = repository.saveAnalyzedMedia(media, media.variants.first())
      val analyzed = repository.getById(analyzedId)!!
      assertEquals(DownloadStatus.ANALYZED.name, analyzed.status)

      // Create a real local file in cacheDir and mark record completed pointing to it
      val localFile = File(context.cacheDir, "achourius_deleted_test.mp4").apply {
        writeText("dummy video bytes")
      }
      val completedId =
        repository.insertOrCreateRecord(
          DownloadRecordEntity(
            originalUrl = "https://www.instagram.com/reel/keepme99/",
            platform = PlatformType.INSTAGRAM.name,
            title = "Reel important",
            description = "Description sauvegardée",
            author = "@creator",
            mediaUrl = "https://cdn.example.com/reel.mp4",
            status = DownloadStatus.COMPLETED.name,
            localContentUri = localFile.toUri().toString(),
            localFileName = localFile.name,
            totalBytes = 17L,
          )
        )

      // Simulate external file deletion from phone storage
      assertTrue(localFile.delete())
      val missingDetected = repository.verifyLocalFilesAvailability(context.contentResolver)
      assertEquals(1, missingDetected)

      val afterMissing = repository.getById(completedId)!!
      assertTrue(afterMissing.localFileDeleted)
      assertEquals(DownloadStatus.COMPLETED.name, afterMissing.status)
      assertEquals("https://www.instagram.com/reel/keepme99/", afterMissing.originalUrl)
      assertEquals("Description sauvegardée", afterMissing.description)

      // Also verify explicit in-app local file deletion keeps original link & metadata intact
      val localFile2 = File(context.cacheDir, "achourius_deleted_test_2.mp4").apply {
        writeText("bytes")
      }
      val id2 =
        repository.insertOrCreateRecord(
          DownloadRecordEntity(
            originalUrl = "https://youtu.be/keep_link_2",
            platform = PlatformType.YOUTUBE.name,
            title = "Vidéo 2",
            status = DownloadStatus.COMPLETED.name,
            localContentUri = localFile2.toUri().toString(),
            localFileName = localFile2.name,
          )
        )
      repository.deleteLocalFileKeepRecord(context.contentResolver, id2).getOrThrow()
      assertFalse(localFile2.exists())
      val afterExplicit = repository.getById(id2)!!
      assertTrue(afterExplicit.localFileDeleted)
      assertEquals("https://youtu.be/keep_link_2", afterExplicit.originalUrl)
    }

  @Test
  fun `history ui distinguishes 5 statuses supports multi-select bulk actions move up-down and deleted file recovery`() {
    val analyzedRec =
      DownloadRecordEntity(
        id = 1L,
        originalUrl = "https://youtu.be/an1",
        platform = PlatformType.YOUTUBE.name,
        title = "Lien Analysé Un",
        status = DownloadStatus.ANALYZED.name,
        priority = DownloadPriority.NORMAL.level,
        sortOrder = 0L,
      )
    val waitingRec =
      DownloadRecordEntity(
        id = 2L,
        originalUrl = "https://x.com/w2",
        platform = PlatformType.X_TWITTER.name,
        title = "En Attente Deux",
        status = DownloadStatus.PAUSED.name,
        priority = DownloadPriority.HIGH.level,
        sortOrder = 1L,
      )
    val activeRec =
      DownloadRecordEntity(
        id = 3L,
        originalUrl = "https://www.facebook.com/watch/?v=3",
        platform = PlatformType.FACEBOOK.name,
        title = "Actif Trois",
        status = DownloadStatus.DOWNLOADING.name,
        progressPercent = 45,
        totalBytes = 1000L,
        downloadedBytes = 450L,
        sortOrder = 2L,
      )
    val completedDeletedRec =
      DownloadRecordEntity(
        id = 4L,
        originalUrl = "https://www.instagram.com/reel/del4/",
        platform = PlatformType.INSTAGRAM.name,
        title = "Terminé Sans Fichier",
        status = DownloadStatus.COMPLETED.name,
        localFileDeleted = true,
        sortOrder = 3L,
      )
    val failedRec =
      DownloadRecordEntity(
        id = 5L,
        originalUrl = "https://www.threads.net/@u/post/5",
        platform = PlatformType.THREADS.name,
        title = "Échoué Cinq",
        status = DownloadStatus.NETWORK_ERROR.name,
        failureMessage = "Connexion coupée",
        sortOrder = 4L,
      )

    val allItems = listOf(analyzedRec, waitingRec, activeRec, completedDeletedRec, failedRec)
    var currentFilter by mutableStateOf(HistoryFilter.ALL)
    var movedCall: Pair<Long, Int>? = null
    var bulkPriorityArgs: Pair<List<Long>, DownloadPriority>? = null
    var bulkRetryIds: List<Long>? = null
    var bulkPauseIds: List<Long>? = null
    var retriedDeletedRecord: DownloadRecordEntity? = null

    composeRule.setContent {
      AchouriusTheme {
        HistoryScreen(
          records = allItems,
          playlists = emptyList(),
          selectedPlaylistId = null,
          selectedPlaylistRecordIds = emptySet(),
          filter = currentFilter,
          searchQuery = "",
          onFilterChanged = { currentFilter = it },
          onSearchChanged = {},
          onSelectPlaylist = {},
          onCreatePlaylist = { _, _ -> },
          onAddRecordToPlaylist = { _, _ -> },
          onRemoveRecordFromPlaylist = { _, _ -> },
          onDeletePlaylistConfirmed = {},
          onRetryRecord = { retriedDeletedRecord = it },
          onPauseRecordsBulk = { bulkPauseIds = it },
          onResumeOrRetryRecordsBulk = { bulkRetryIds = it },
          onChangePriorityBulk = { ids, prio -> bulkPriorityArgs = ids to prio },
          onMoveRecordStep = { id, dir, _ -> movedCall = id to dir },
          onOpenInBrowser = {},
          onDeleteConfirmed = {},
          onShowMessage = {},
        )
      }
    }

    composeRule.waitForIdle()

    // Enable reorder mode and test move down on top item (#1)
    composeRule.onNodeWithTag("toggle_reorder_button").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("move_down_1").performClick()
    assertEquals(1L to +1, movedCall)
    composeRule.onNodeWithTag("toggle_reorder_button").performClick()
    composeRule.waitForIdle()

    // Test all 5 distinct filter tabs
    composeRule.onNodeWithTag("history_filter_row").performScrollToNode(hasTestTag("history_filter_analyzed"))
    composeRule.onNodeWithTag("history_filter_analyzed").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithText("Lien Analysé Un").assertIsDisplayed()
    assertEquals(0, composeRule.onAllNodesWithTag("history_item_2").fetchSemanticsNodes().size)

    composeRule.onNodeWithTag("history_filter_row").performScrollToNode(hasTestTag("history_filter_waiting"))
    composeRule.onNodeWithTag("history_filter_waiting").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithText("En Attente Deux").assertIsDisplayed()

    composeRule.onNodeWithTag("history_filter_row").performScrollToNode(hasTestTag("history_filter_active"))
    composeRule.onNodeWithTag("history_filter_active").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithText("Actif Trois").assertIsDisplayed()

    composeRule.onNodeWithTag("history_filter_row").performScrollToNode(hasTestTag("history_filter_failed_preserved"))
    composeRule.onNodeWithTag("history_filter_failed_preserved").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithText("Échoué Cinq").assertIsDisplayed()

    composeRule.onNodeWithTag("history_filter_row").performScrollToNode(hasTestTag("history_filter_completed"))
    composeRule.onNodeWithTag("history_filter_completed").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("history_list").performScrollToNode(hasTestTag("history_item_4"))
    composeRule.onNodeWithTag("local_deleted_badge_4", useUnmergedTree = true).assertIsDisplayed()
    composeRule.onNodeWithTag("retry_record_button_4").performScrollTo().performClick()
    composeRule.waitForIdle()
    assertEquals(4L, retriedDeletedRecord?.id)

    // Back to ALL and test Multi-Select + Bulk Priority / Pause / Resume-Retry
    composeRule.onNodeWithTag("history_list").performScrollToIndex(0)
    composeRule.onNodeWithTag("history_filter_row").performScrollToNode(hasTestTag("history_filter_all"))
    composeRule.onNodeWithTag("history_filter_all").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("toggle_multiselect_button").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("bulk_select_all_button").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithText("5 sélectionné(s)").assertIsDisplayed()

    // Bulk priority -> URGENT
    composeRule.onNodeWithTag("bulk_actions_row").performScrollToNode(hasTestTag("bulk_priority_button"))
    composeRule.onNodeWithTag("bulk_priority_button").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("priority_option_urgent").performClick()
    composeRule.onNodeWithTag("confirm_priority_button").performClick()
    composeRule.waitForIdle()
    assertEquals(DownloadPriority.URGENT, bulkPriorityArgs?.second)
    assertEquals(5, bulkPriorityArgs?.first?.size)

    // Bulk resume/retry and bulk pause
    composeRule.onNodeWithTag("bulk_actions_row").performScrollToNode(hasTestTag("bulk_retry_resume_button"))
    composeRule.onNodeWithTag("bulk_retry_resume_button").performClick()
    assertEquals(5, bulkRetryIds?.size)
    composeRule.onNodeWithTag("bulk_actions_row").performScrollToNode(hasTestTag("bulk_pause_button"))
    composeRule.onNodeWithTag("bulk_pause_button").performClick()
    assertEquals(5, bulkPauseIds?.size)

    // Scroll check on list stays smooth
    composeRule.onNodeWithTag("history_list").performScrollToNode(hasTestTag("history_item_5"))
    composeRule.onNodeWithTag("history_item_5").assertIsDisplayed()
  }
}
