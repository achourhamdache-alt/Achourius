package com.example

import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AchouriusDatabase
import com.example.data.local.DownloadRecordEntity
import com.example.data.local.DownloadRepository
import com.example.model.DownloadStatus
import com.example.model.PlatformType
import com.example.player.AchouriusPlaybackService
import com.example.player.AudioInterruptionEvent
import com.example.player.AudioInterruptionPolicy
import com.example.player.AudioInterruptionState
import com.example.player.ManualRotationMode
import com.example.player.PlaybackGeometryCalculator
import com.example.player.PlaybackLaunchRequest
import com.example.player.PlaybackUiSnapshot
import com.example.player.SleepTimerOption
import com.example.player.VideoAspectPreset
import com.example.player.VideoOrientationCategory
import com.example.ui.components.MiniPlayerBar
import com.example.ui.screens.MediaPlayerScreen
import com.example.ui.theme.AchouriusTheme
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MediaPlayerPlaybackTest {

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
    repository = DownloadRepository(dao = db.downloadRecordDao(), database = db)
  }

  @After
  fun teardown() {
    db.close()
  }

  @Test
  fun `handles 9-16 vertical 16-9 horizontal 4-5 portrait embedded rotations and safe PiP clamping`() {
    // 1. Vertical 9:16 video
    val vertical = PlaybackGeometryCalculator.computeVideoGeometry(1080, 1920, 0, 1f)
    assertEquals(VideoOrientationCategory.VERTICAL_9_16, vertical.category)
    assertTrue(vertical.isNaturallyPortrait)
    assertEquals(9f / 16f, vertical.effectiveRatio, 0.01f)
    val verticalPip = PlaybackGeometryCalculator.computeSafePipAspectRatio(vertical.effectiveRatio)
    assertTrue(verticalPip.toFloat() in 0.4184f..2.39f)

    // 2. Horizontal 16:9 video
    val horizontal = PlaybackGeometryCalculator.computeVideoGeometry(1920, 1080, 0, 1f)
    assertEquals(VideoOrientationCategory.HORIZONTAL_16_9, horizontal.category)
    assertFalse(horizontal.isNaturallyPortrait)
    assertEquals(16f / 9f, horizontal.effectiveRatio, 0.01f)
    val horizontalPip = PlaybackGeometryCalculator.computeSafePipAspectRatio(horizontal.effectiveRatio)
    assertTrue(horizontalPip.toFloat() in 0.4184f..2.39f)

    // 3. Portrait 4:5 (Instagram feed)
    val fourFive = PlaybackGeometryCalculator.computeVideoGeometry(1080, 1350, 0, 1f)
    assertEquals(VideoOrientationCategory.PORTRAIT_4_5, fourFive.category)
    assertTrue(fourFive.isNaturallyPortrait)
    assertEquals(0.8f, fourFive.effectiveRatio, 0.01f)

    // 4. Embedded 90-degree & 270-degree rotation transforms 1920x1080 into 9:16 portrait
    val rotated90 = PlaybackGeometryCalculator.computeVideoGeometry(1920, 1080, 90, 1f)
    assertEquals(VideoOrientationCategory.VERTICAL_9_16, rotated90.category)
    assertEquals(1080, rotated90.width)
    assertEquals(1920, rotated90.height)
    assertTrue(rotated90.badgeLabel.contains("Rot. 90°"))

    val rotated270 = PlaybackGeometryCalculator.computeVideoGeometry(1920, 1080, 270, 1f)
    assertEquals(VideoOrientationCategory.VERTICAL_9_16, rotated270.category)
    assertTrue(rotated270.badgeLabel.contains("Rot. 270°"))

    // 5. Extreme ratios stay clamped safely inside Android PiP limits [0.418410, 2.390000]
    val tooTallPip = PlaybackGeometryCalculator.computeSafePipAspectRatio(0.18f)
    val tooWidePip = PlaybackGeometryCalculator.computeSafePipAspectRatio(3.8f)
    assertTrue(tooTallPip.toFloat() >= 0.419f)
    assertTrue(tooWidePip.toFloat() <= 2.39f)
  }

  @Test
  fun `handles phone calls transient audio interruptions ducking noisy output and auto-resume`() {
    // 1. State-machine verification for calls, ducking, permanent focus loss, and headphones unplug
    var state = AudioInterruptionState()

    // Incoming phone call while actively playing
    state = AudioInterruptionPolicy.reduce(state, AudioInterruptionEvent.PHONE_CALL_STARTED, wasActivelyPlaying = true)
    assertTrue(state.isPausedByInterruption)
    assertTrue(state.shouldResumeWhenFocusReturns)
    assertTrue(state.statusNote?.contains("appel", ignoreCase = true) == true)

    // Phone call ends -> auto-resume signaled
    state = AudioInterruptionPolicy.reduce(state, AudioInterruptionEvent.PHONE_CALL_ENDED, wasActivelyPlaying = false)
    assertFalse(state.isPausedByInterruption)
    assertTrue(state.statusNote?.contains("Reprise", ignoreCase = true) == true)

    // Transient ducking (e.g. navigation announcement) -> lowered to 0.25f then restored to 1.0f
    state = AudioInterruptionPolicy.reduce(state, AudioInterruptionEvent.TRANSIENT_LOSS_DUCK, wasActivelyPlaying = true)
    assertTrue(state.isDucked)
    assertEquals(0.25f, state.targetVolumeScale, 0.01f)
    state = AudioInterruptionPolicy.reduce(state, AudioInterruptionEvent.FOCUS_GAINED, wasActivelyPlaying = true)
    assertFalse(state.isDucked)
    assertEquals(1.0f, state.targetVolumeScale, 0.01f)

    // Permanent focus loss (another media player) -> pauses without auto-resuming
    val permanent = AudioInterruptionPolicy.reduce(AudioInterruptionState(), AudioInterruptionEvent.PERMANENT_LOSS, wasActivelyPlaying = true)
    assertTrue(permanent.isPausedByInterruption)
    assertFalse(permanent.shouldResumeWhenFocusReturns)

    // Wired/Bluetooth audio output disconnected -> pauses cleanly
    val noisy = AudioInterruptionPolicy.reduce(AudioInterruptionState(), AudioInterruptionEvent.AUDIO_BECOMING_NOISY, wasActivelyPlaying = true)
    assertTrue(noisy.isPausedByInterruption)
    assertFalse(noisy.shouldResumeWhenFocusReturns)

    // Write a minimal valid 16-bit mono PCM WAV file (1 second) and loop it so ExoPlayer stays in active playback.
    val wavFile = java.io.File.createTempFile("achourius_silence_", ".wav", context.cacheDir)
    val pcmBytes = ByteArray(16000) // 1s mono 8kHz 16-bit silence
    val wavOut = java.io.ByteArrayOutputStream()
    fun writeLeInt(v: Int) {
      wavOut.write(v and 0xFF)
      wavOut.write((v shr 8) and 0xFF)
      wavOut.write((v shr 16) and 0xFF)
      wavOut.write((v shr 24) and 0xFF)
    }
    fun writeLeShort(v: Int) {
      wavOut.write(v and 0xFF)
      wavOut.write((v shr 8) and 0xFF)
    }
    wavOut.write("RIFF".toByteArray(Charsets.US_ASCII))
    writeLeInt(36 + pcmBytes.size)
    wavOut.write("WAVEfmt ".toByteArray(Charsets.US_ASCII))
    writeLeInt(16)
    writeLeShort(1) // PCM
    writeLeShort(1) // mono
    writeLeInt(8000) // sample rate
    writeLeInt(16000) // byte rate
    writeLeShort(2) // block align
    writeLeShort(16) // bits per sample
    wavOut.write("data".toByteArray(Charsets.US_ASCII))
    writeLeInt(pcmBytes.size)
    wavOut.write(pcmBytes)
    wavFile.writeBytes(wavOut.toByteArray())

    fun awaitMainCondition(timeoutMs: Long = 3_000L, predicate: () -> Boolean) {
      val deadline = System.currentTimeMillis() + timeoutMs
      while (!predicate() && System.currentTimeMillis() < deadline) {
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        Thread.sleep(15)
      }
      Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    // 2. Real ExoPlayer AudioFocus + BecomingNoisy integration under Robolectric
    val player =
      ExoPlayer.Builder(context)
        .setAudioAttributes(
          AudioAttributes.Builder()
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .setUsage(C.USAGE_MEDIA)
            .build(),
          /* handleAudioFocus = */ true,
        )
        .setHandleAudioBecomingNoisy(true)
        .build()

    try {
      player.repeatMode = Player.REPEAT_MODE_ONE
      player.setMediaItem(
        AchouriusPlaybackService.buildMediaItem(
          PlaybackLaunchRequest(
            recordId = 10L,
            mediaUri = wavFile.toURI().toString(),
            title = "Test Audio Interruption",
            mimeType = MimeTypes.AUDIO_WAV,
            externalSubtitleUri = "content://subs/test.srt",
          )
        )
      )
      assertEquals(1, player.currentMediaItem?.localConfiguration?.subtitleConfigurations?.size)
      player.setPlaybackSpeed(1.5f)
      assertEquals(1.5f, player.playbackParameters.speed, 0.01f)

      // Toggle subtitle preferences on/off
      val disabledSubs =
        AchouriusPlaybackService.configureSubtitlePreferences(player.trackSelectionParameters, enabled = false)
      assertTrue(disabledSubs.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT))
      val enabledSubs =
        AchouriusPlaybackService.configureSubtitlePreferences(disabledSubs, enabled = true)
      assertFalse(enabledSubs.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT))

      // Prepare & start playback so ExoPlayer's playback thread acquires audio focus and activates BecomingNoisy receiver
      player.prepare()
      player.play()

      val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
      val shadowAudio = Shadows.shadowOf(audioManager)
      awaitMainCondition {
        shadowAudio.lastAudioFocusRequest != null && player.playbackState != Player.STATE_IDLE
      }

      val focusListener = shadowAudio.lastAudioFocusRequest?.listener
      assertNotNull("Expected ExoPlayer to request AudioFocus once prepared", focusListener)

      // Simulate incoming call / transient audio interruption
      focusListener!!.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
      awaitMainCondition {
        player.playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_TRANSIENT_AUDIO_FOCUS_LOSS
      }
      assertEquals(
        Player.PLAYBACK_SUPPRESSION_REASON_TRANSIENT_AUDIO_FOCUS_LOSS,
        player.playbackSuppressionReason,
      )

      // Simulate call ended -> focus regained -> automatic resume
      focusListener.onAudioFocusChange(AudioManager.AUDIOFOCUS_GAIN)
      awaitMainCondition {
        player.playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_NONE && player.playWhenReady
      }
      assertEquals(Player.PLAYBACK_SUPPRESSION_REASON_NONE, player.playbackSuppressionReason)
      assertTrue(player.playWhenReady)

      // Simulate permanent audio focus loss (another app started playing)
      focusListener.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS)
      awaitMainCondition { !player.playWhenReady }
      assertFalse(player.playWhenReady)

      // Simulate headphones unplugged (ACTION_AUDIO_BECOMING_NOISY)
      player.play()
      awaitMainCondition { player.playWhenReady }
      val app = ApplicationProvider.getApplicationContext<Application>()
      var noisyReceiver =
        Shadows.shadowOf(app).registeredReceivers
          .firstOrNull { it.intentFilter.hasAction(AudioManager.ACTION_AUDIO_BECOMING_NOISY) }
      awaitMainCondition {
        noisyReceiver =
          Shadows.shadowOf(app).registeredReceivers
            .firstOrNull { it.intentFilter.hasAction(AudioManager.ACTION_AUDIO_BECOMING_NOISY) }
        noisyReceiver != null
      }
      assertNotNull("Expected AudioBecomingNoisyReceiver to be registered while playing", noisyReceiver)
      noisyReceiver!!.broadcastReceiver.onReceive(context, Intent(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
      awaitMainCondition { !player.playWhenReady }
      assertFalse(player.playWhenReady)
    } finally {
      player.release()
      wavFile.delete()
    }
  }

  @Test
  fun `persists auto-resume playback position speed external subtitle and manifest configuration`() =
    runTest {
      // 1. Verify Room persistence & resume calculation (skips start < 2s & completed near end)
      val recordId =
        repository.insertOrCreateRecord(
          DownloadRecordEntity(
            originalUrl = "https://cdn.example.com/clip.mp4",
            platform = PlatformType.DIRECT.name,
            title = "Clip Reprise Auto",
            mimeType = "video/mp4",
            status = DownloadStatus.COMPLETED.name,
            localContentUri = "file:///tmp/clip.mp4",
          )
        )
      repository.updatePlaybackState(recordId, positionMs = 45_200L, durationMs = 120_000L, speed = 1.25f)
      repository.updateExternalSubtitleUri(recordId, "content://subs/clip_fr.vtt")

      val saved = repository.getById(recordId)!!
      val req = PlaybackLaunchRequest.fromRecord(saved)!!
      assertEquals(45_200L, req.resumePositionMs)
      assertEquals(1.25f, req.speed, 0.01f)
      assertEquals("content://subs/clip_fr.vtt", req.externalSubtitleUri)

      // Near-end videos restart at 0ms instead of resuming 1s before the end
      assertEquals(0L, PlaybackGeometryCalculator.computeResumeSeekPosition(118_500L, 120_000L))
      assertEquals(0L, PlaybackGeometryCalculator.computeResumeSeekPosition(1_200L, 120_000L))

      // 2. Verify Manifest Activity & Foreground MediaPlayback Service configuration
      val pm = context.packageManager
      val pkgInfo =
        pm.getPackageInfo(
          context.packageName,
          PackageManager.GET_ACTIVITIES or PackageManager.GET_SERVICES or PackageManager.GET_PERMISSIONS,
        )
      val mainActivity = pkgInfo.activities?.first { it.name.endsWith("MainActivity") }!!
      val requiredConfigFlags =
        ActivityInfo.CONFIG_ORIENTATION or
          ActivityInfo.CONFIG_SCREEN_SIZE or
          ActivityInfo.CONFIG_SMALLEST_SCREEN_SIZE or
          ActivityInfo.CONFIG_SCREEN_LAYOUT
      assertEquals(requiredConfigFlags, mainActivity.configChanges and requiredConfigFlags)

      val serviceInfo = pkgInfo.services?.firstOrNull { it.name.endsWith("AchouriusPlaybackService") }
      assertNotNull(serviceInfo)
      assertEquals(
        ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
        serviceInfo!!.foregroundServiceType and ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
      )

      val permissions = pkgInfo.requestedPermissions?.toSet().orEmpty()
      assertTrue(permissions.contains("android.permission.FOREGROUND_SERVICE"))
      assertTrue(permissions.contains("android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK"))
      assertTrue(permissions.contains("android.permission.WAKE_LOCK"))
    }

  @Test
  fun `player ui supports orientation rotation fullscreen pip stop speed sleep timer subtitles and mini-player`() {
    var snapshot by mutableStateOf(
      PlaybackUiSnapshot(
        activeRecordId = 1L,
        title = "Vidéo Verticale 9:16",
        mediaUri = "file:///tmp/v.mp4",
        isPlaying = false,
        hasActiveMedia = true,
        positionMs = 30_000L,
        durationMs = 120_000L,
        playbackSpeed = 1.0f,
        videoGeometry = PlaybackGeometryCalculator.computeVideoGeometry(1080, 1920, 90, 1f),
        aspectPreset = VideoAspectPreset.ADAPTIVE_FIT,
        rotationMode = ManualRotationMode.AUTO,
        sleepTimerOption = SleepTimerOption.OFF,
        subtitlesEnabled = true,
        keepScreenOn = true,
        resumedFromMs = 30_000L,
        interruptionNote = "Lecture en pause pendant l'appel téléphonique.",
      )
    )
    var isFullscreen by mutableStateOf(false)
    var isInPip by mutableStateOf(false)
    var pipRequested = false
    var stopped = false
    var restarted = false

    composeRule.setContent {
      AchouriusTheme {
        MediaPlayerScreen(
          snapshot = snapshot,
          activeCues = listOf("Sous-titre test visible"),
          player = null,
          isInPipMode = isInPip,
          isFullscreen = isFullscreen,
          onToggleFullscreen = { isFullscreen = !isFullscreen },
          onCycleRotation = {
            val all = ManualRotationMode.entries
            snapshot = snapshot.copy(rotationMode = all[(all.indexOf(snapshot.rotationMode) + 1) % all.size])
          },
          onCycleAspectPreset = {
            val all = VideoAspectPreset.entries
            snapshot = snapshot.copy(aspectPreset = all[(all.indexOf(snapshot.aspectPreset) + 1) % all.size])
          },
          onEnterPip = { pipRequested = true },
          onTogglePlayPause = { snapshot = snapshot.copy(isPlaying = !snapshot.isPlaying) },
          onSeekTo = { snapshot = snapshot.copy(positionMs = it) },
          onSeekBy = { snapshot = snapshot.copy(positionMs = (snapshot.positionMs + it).coerceAtLeast(0L)) },
          onRestartFromBeginning = {
            restarted = true
            snapshot = snapshot.copy(positionMs = 0L, resumedFromMs = null)
          },
          onStopPlayback = { stopped = true },
          onSelectSpeed = { snapshot = snapshot.copy(playbackSpeed = it) },
          onSelectSleepTimer = {
            snapshot = snapshot.copy(sleepTimerOption = it, sleepTimerRemainingMs = it.durationMs)
          },
          onToggleKeepScreenOn = { snapshot = snapshot.copy(keepScreenOn = !snapshot.keepScreenOn) },
          onToggleSubtitles = { snapshot = snapshot.copy(subtitlesEnabled = it) },
          onSelectSubtitleTrack = {},
          onAttachExternalSubtitle = {},
          onClosePlayer = {},
        )
      }
    }

    composeRule.waitForIdle()
    composeRule.onNodeWithTag("player_aspect_badge").assertIsDisplayed()
    composeRule.onNodeWithTag("subtitle_overlay").assertIsDisplayed()
    composeRule.onNodeWithTag("player_interruption_banner").assertIsDisplayed()
    composeRule.onNodeWithTag("resume_banner").assertIsDisplayed()

    // Restart from beginning clears resume banner
    composeRule.onNodeWithTag("restart_from_beginning_button").performClick()
    composeRule.waitForIdle()
    assertTrue(restarted)
    assertNull(snapshot.resumedFromMs)

    // Toggle manual rotation & fullscreen & keep screen on & aspect ratio
    composeRule.onNodeWithTag("rotate_player_button").performClick()
    assertEquals(ManualRotationMode.PORTRAIT, snapshot.rotationMode)
    composeRule.onNodeWithTag("rotate_player_button").performClick()
    assertEquals(ManualRotationMode.LANDSCAPE, snapshot.rotationMode)

    composeRule.onNodeWithTag("fullscreen_button").performClick()
    assertTrue(isFullscreen)

    composeRule.onNodeWithTag("pip_button").performClick()
    assertTrue(pipRequested)

    composeRule.onNodeWithTag("keep_screen_on_button").performClick()
    assertFalse(snapshot.keepScreenOn)

    composeRule.onNodeWithTag("aspect_ratio_button").performClick()
    assertEquals(VideoAspectPreset.CROP_FILL, snapshot.aspectPreset)

    // Speed picker -> 1.5x
    composeRule.onNodeWithTag("speed_button").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("speed_option_1.5").performClick()
    composeRule.waitForIdle()
    assertEquals(1.5f, snapshot.playbackSpeed, 0.01f)

    // Sleep timer picker -> 15 min
    composeRule.onNodeWithTag("sleep_timer_button").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("sleep_option_min_15").performClick()
    composeRule.waitForIdle()
    assertEquals(SleepTimerOption.MIN_15, snapshot.sleepTimerOption)
    composeRule.onNodeWithTag("player_sleep_badge").assertIsDisplayed()

    // Subtitles toggle off hides subtitle overlay
    composeRule.onNodeWithTag("subtitles_button").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("toggle_subtitles_switch").performClick()
    composeRule.onNodeWithText("Fermer").performClick()
    composeRule.waitForIdle()
    assertFalse(snapshot.subtitlesEnabled)

    // Stop button triggers full stop
    composeRule.onNodeWithTag("stop_player_button").performClick()
    assertTrue(stopped)

    // Entering PiP hides overlay controls while keeping video surface alive
    isInPip = true
    composeRule.waitForIdle()
    assertEquals(0, composeRule.onAllNodesWithTagCompat("stop_player_button"))
  }

  @Test
  fun `mini player bar allows play pause and stop while audio plays in background`() {
    var toggled = false
    var stopped = false
    composeRule.setContent {
      AchouriusTheme {
        MiniPlayerBar(
          snapshot =
            PlaybackUiSnapshot(
              activeRecordId = 7L,
              title = "Podcast Arrière-Plan",
              isAudioOnlyMedia = true,
              isPlaying = true,
              hasActiveMedia = true,
              positionMs = 15_000L,
              durationMs = 90_000L,
            ),
          onOpenPlayer = {},
          onTogglePlayPause = { toggled = true },
          onStopPlayback = { stopped = true },
        )
      }
    }
    composeRule.onNodeWithTag("mini_player_bar").assertIsDisplayed()
    composeRule.onNodeWithTag("mini_player_play_pause").performClick()
    assertTrue(toggled)
    composeRule.onNodeWithTag("mini_player_stop").performClick()
    assertTrue(stopped)
  }

  private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.onAllNodesWithTagCompat(
    tag: String
  ): Int = onAllNodes(androidx.compose.ui.test.hasTestTag(tag)).fetchSemanticsNodes().size
}
