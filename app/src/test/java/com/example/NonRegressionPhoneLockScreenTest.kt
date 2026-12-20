package com.example

import android.content.res.Configuration
import android.view.View
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import com.example.player.PlaybackUiSnapshot
import com.example.ui.screens.MediaPlayerScreen
import com.example.ui.theme.AchouriusTheme
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h740dp-port")
class NonRegressionPhoneLockScreenTest {

  @get:Rule val composeRule = createAndroidComposeRule<MainActivity>()

  @Test
  fun `smartphone portrait runs full maintenance diagnostic check and handles orientation switch`() {
    composeRule.waitForIdle()

    // Navigate to Protection & Maintenance center
    composeRule.onNodeWithTag("nav_tab_protection").performClick()
    composeRule.waitForIdle()

    composeRule
      .onNodeWithTag("protection_list")
      .performScrollToNode(hasTestTag("maintenance_full_check_button"))
    composeRule.onNodeWithTag("maintenance_full_check_button").assertIsDisplayed().performClick()
    composeRule.waitForIdle()

    composeRule.onNodeWithTag("overall_diagnostic_status_badge").assertIsDisplayed()

    // Rotate smartphone portrait -> landscape while staying on Protection tab
    composeRule.activityRule.scenario.onActivity { activity ->
      val landscape = Configuration(activity.resources.configuration).apply {
        orientation = Configuration.ORIENTATION_LANDSCAPE
      }
      activity.onConfigurationChanged(landscape)
      assertFalse(activity.isFinishing)
    }
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("maintenance_center_card").assertIsDisplayed()
  }

  @Test
  fun `player keeps screen awake only for active foreground video and releases on pause or audio lock screen`() {
    var snapshot by mutableStateOf(
      PlaybackUiSnapshot(
        activeRecordId = 10L,
        title = "Vidéo Active",
        mediaUri = "file:///tmp/video.mp4",
        isPlaying = true,
        hasActiveMedia = true,
        isAudioOnlyMedia = false,
        keepScreenOn = true,
      )
    )
    var capturedView: View? = null

    composeRule.activityRule.scenario.onActivity { activity ->
      activity.setContent {
        AchouriusTheme {
          capturedView = LocalView.current
          MediaPlayerScreen(
            snapshot = snapshot,
            activeCues = emptyList(),
            player = null,
            isInPipMode = false,
            isFullscreen = false,
            onToggleFullscreen = {},
            onCycleRotation = {},
            onCycleAspectPreset = {},
            onEnterPip = {},
            onTogglePlayPause = {},
            onSeekTo = {},
            onSeekBy = {},
            onRestartFromBeginning = {},
            onStopPlayback = {},
            onSelectSpeed = {},
            onSelectSleepTimer = {},
            onToggleKeepScreenOn = {},
            onToggleSubtitles = {},
            onSelectSubtitleTrack = {},
            onAttachExternalSubtitle = {},
            onClosePlayer = {},
          )
        }
      }
    }

    composeRule.waitForIdle()
    val hostView = capturedView
    assertNotNull(hostView)
    assertTrue("Active foreground video must keep screen on", hostView!!.keepScreenOn)

    // Switch to audio-only background/lock-screen playback -> screen must be allowed to lock/turn off
    snapshot = snapshot.copy(isAudioOnlyMedia = true)
    composeRule.waitForIdle()
    assertFalse("Audio playback must allow screen lock", hostView.keepScreenOn)

    // Back to video but paused -> screen must be allowed to sleep
    snapshot = snapshot.copy(isAudioOnlyMedia = false, isPlaying = false)
    composeRule.waitForIdle()
    assertFalse("Paused video must release keepScreenOn", hostView.keepScreenOn)
  }
}
