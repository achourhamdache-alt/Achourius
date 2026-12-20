package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.TemporaryPreviewContent
import com.example.model.DownloadStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TemporaryPreviewContentTest {

  @Test
  fun `temporary preview dataset uses negative ids valid local thumbnails and consistent collections`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val dataset = TemporaryPreviewContent.build(context)

    assertEquals(8, dataset.records.size)
    assertEquals(3, dataset.playlists.size)

    val recordIds = dataset.records.map { it.id }.toSet()
    assertEquals("All preview record IDs must be unique", dataset.records.size, recordIds.size)
    assertTrue(
      "All preview record IDs must be negative to avoid Room collisions",
      recordIds.all { TemporaryPreviewContent.isPreviewId(it) },
    )

    val statuses = dataset.records.map { DownloadStatus.fromName(it.status) }.toSet()
    assertTrue(DownloadStatus.COMPLETED in statuses)
    assertTrue(DownloadStatus.DOWNLOADING in statuses)
    assertTrue(DownloadStatus.PAUSED in statuses)
    assertTrue(DownloadStatus.ANALYZED in statuses)
    assertTrue(DownloadStatus.QUEUED in statuses)
    assertTrue(DownloadStatus.NETWORK_ERROR in statuses)

    dataset.records.forEach { record ->
      val thumb = record.thumbnailUrl
      if (thumb != null) {
        assertTrue(
          "Preview thumbnail URI must be a local android.resource URI: $thumb",
          thumb.startsWith("android.resource://${context.packageName}/"),
        )
      }
    }

    dataset.playlists.forEach { pl ->
      assertTrue(TemporaryPreviewContent.isPreviewId(pl.id))
      val mapped = dataset.playlistRecordIds[pl.id].orEmpty()
      assertEquals(mapped.size, pl.itemCount)
      assertTrue(mapped.all { it in recordIds })
    }
  }
}
