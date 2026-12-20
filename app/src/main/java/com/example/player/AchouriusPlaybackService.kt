package com.example.player

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSession.ConnectionResult
import androidx.media3.session.MediaSession.ControllerInfo
import androidx.media3.session.MediaSession.MediaItemsWithStartPosition
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.example.MainActivity
import com.example.R
import com.example.data.local.AchouriusDatabase
import com.example.data.local.DownloadRecordEntity
import com.example.data.local.DownloadRepository
import com.example.data.local.UserPreferencesRepository
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(UnstableApi::class)
class AchouriusPlaybackService : MediaSessionService() {
  private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

  private var exoPlayer: ExoPlayer? = null
  private var mediaSession: MediaSession? = null
  private var progressSyncJob: Job? = null
  private var sleepTimerJob: Job? = null
  private var interruptionState = AudioInterruptionState()
  private var lastPersistedAtMs = 0L
  private val audioEqualizerManager = AudioEqualizerManager()

  @Volatile private var lazyRepository: DownloadRepository? = null

  private suspend fun getRepositoryAsync(): DownloadRepository =
    withContext(Dispatchers.IO) {
      lazyRepository
        ?: synchronized(this@AchouriusPlaybackService) {
          lazyRepository
            ?: run {
              val db = AchouriusDatabase.getInstance(applicationContext)
              DownloadRepository(
                dao = db.downloadRecordDao(),
                playlistDao = db.playlistDao(),
                database = db,
                preferencesRepository = UserPreferencesRepository(applicationContext),
                usageStatsDao = db.usageStatsDao(),
              ).also { lazyRepository = it }
            }
        }
    }

  override fun onCreate() {
    super.onCreate()
    ensureNotificationChannel()

    val notificationProvider =
      DefaultMediaNotificationProvider.Builder(this)
        .setChannelId(NOTIFICATION_CHANNEL_ID)
        .setChannelName(R.string.playback_notification_channel_name)
        .setNotificationId(NOTIFICATION_ID)
        .build()
    notificationProvider.setSmallIcon(R.drawable.ic_play_playback)
    setMediaNotificationProvider(notificationProvider)

    val audioAttributes =
      AudioAttributes.Builder()
        .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
        .setUsage(C.USAGE_MEDIA)
        .build()

    val renderersFactory = DefaultRenderersFactory(this).setEnableDecoderFallback(true)

    val player =
      ExoPlayer.Builder(this, renderersFactory)
        .setMediaSourceFactory(DefaultMediaSourceFactory(this))
        .setAudioAttributes(audioAttributes, /* handleAudioFocus = */ true)
        .setHandleAudioBecomingNoisy(true)
        .setWakeMode(C.WAKE_MODE_NETWORK)
        .setSeekBackIncrementMs(10_000L)
        .setSeekForwardIncrementMs(10_000L)
        .build()

    player.addListener(playerListener)
    exoPlayer = player

    val stopCommandButton =
      CommandButton.Builder(CommandButton.ICON_STOP)
        .setDisplayName(getString(R.string.playback_action_stop))
        .setSessionCommand(SessionCommand(ACTION_STOP_PLAYBACK, Bundle.EMPTY))
        .setCustomIconResId(R.drawable.ic_stop_playback)
        .build()

    val openPlayerIntent =
      Intent(this, MainActivity::class.java).apply {
        action = Intent.ACTION_VIEW
        putExtra(EXTRA_OPEN_PLAYER, true)
        addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
      }
    val sessionActivityPendingIntent =
      PendingIntent.getActivity(
        this,
        REQUEST_CODE_SESSION_ACTIVITY,
        openPlayerIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )

    mediaSession =
      MediaSession.Builder(this, player)
        .setSessionActivity(sessionActivityPendingIntent)
        .setMediaButtonPreferences(listOf(stopCommandButton))
        .setCallback(
          object : MediaSession.Callback {
            override fun onConnect(
              session: MediaSession,
              controller: ControllerInfo,
            ): ConnectionResult {
              val sessionCommands =
                ConnectionResult.DEFAULT_SESSION_COMMANDS
                  .buildUpon()
                  .add(SessionCommand(ACTION_STOP_PLAYBACK, Bundle.EMPTY))
                  .add(SessionCommand(ACTION_SET_SLEEP_TIMER, Bundle.EMPTY))
                  .add(SessionCommand(ACTION_SET_EQUALIZER, Bundle.EMPTY))
                  .build()
              return ConnectionResult.AcceptedResultBuilder(session, controller)
                .setAvailableSessionCommands(sessionCommands)
                .setMediaButtonPreferences(listOf(stopCommandButton))
                .build()
            }

            override fun onCustomCommand(
              session: MediaSession,
              controller: ControllerInfo,
              customCommand: SessionCommand,
              args: Bundle,
            ): ListenableFuture<SessionResult> {
              when (customCommand.customAction) {
                ACTION_STOP_PLAYBACK -> {
                  stopPlaybackAndService(clearActiveMedia = true)
                  return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }
                ACTION_SET_SLEEP_TIMER -> {
                  val optionName = args.getString(EXTRA_SLEEP_TIMER_OPTION)
                  val option =
                    SleepTimerOption.entries.firstOrNull { it.name == optionName }
                      ?: SleepTimerOption.OFF
                  applySleepTimer(option)
                  return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }
                ACTION_SET_EQUALIZER -> {
                  val eqConfig =
                    AudioEqualizerConfig(
                      enabled = args.getBoolean(EXTRA_EQ_ENABLED, false),
                      preset = EqualizerPreset.fromName(args.getString(EXTRA_EQ_PRESET)),
                      bandLevelsMb = args.getIntArray(EXTRA_EQ_BANDS)?.toList() ?: List(5) { 0 },
                      bassBoostStrength = args.getInt(EXTRA_EQ_BASS_BOOST, 0),
                      loudnessGainMb = args.getInt(EXTRA_EQ_LOUDNESS, 0),
                    ).normalized()
                  PlaybackStateBridge.update { it.copy(equalizerConfig = eqConfig) }
                  val sessionId = exoPlayer?.audioSessionId ?: C.AUDIO_SESSION_ID_UNSET
                  if (sessionId != C.AUDIO_SESSION_ID_UNSET) {
                    audioEqualizerManager.attachToAudioSession(sessionId, eqConfig)
                  } else {
                    audioEqualizerManager.applyConfig(eqConfig)
                  }
                  return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }
              }
              return super.onCustomCommand(session, controller, customCommand, args)
            }

            override fun onPlaybackResumption(
              mediaSession: MediaSession,
              controller: ControllerInfo,
              isForPlayback: Boolean,
            ): ListenableFuture<MediaItemsWithStartPosition> {
              val future = SettableFuture.create<MediaItemsWithStartPosition>()
              serviceScope.launch(Dispatchers.IO) {
                val itemResult =
                  runCatching {
                    val db = AchouriusDatabase.getInstance(applicationContext)
                    val completed = db.downloadRecordDao().getCompletedRecordsSnapshot()
                    val candidate =
                      completed
                        .filter { !it.localFileDeleted && !it.localContentUri.isNullOrBlank() }
                        .maxByOrNull { it.updatedAt }
                    candidate?.let { rec ->
                      val req = PlaybackLaunchRequest.fromRecord(rec)
                      if (req != null) {
                        val mediaItem = buildMediaItem(req)
                        MediaItemsWithStartPosition(listOf(mediaItem), 0, req.resumePositionMs)
                      } else {
                        null
                      }
                    }
                  }.getOrNull()

                if (itemResult != null) {
                  future.set(itemResult)
                } else {
                  future.setException(IllegalStateException("Aucun média local prêt pour la reprise."))
                }
              }
              return future
            }
          }
        )
        .build()
  }

  override fun onGetSession(controllerInfo: ControllerInfo): MediaSession? = mediaSession

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    if (intent?.action == ACTION_STOP_PLAYBACK) {
      stopPlaybackAndService(clearActiveMedia = true)
      return START_NOT_STICKY
    }
    return super.onStartCommand(intent, flags, startId)
  }

  override fun onTaskRemoved(rootIntent: Intent?) {
    val player = exoPlayer
    if (player == null || !player.playWhenReady || player.mediaItemCount == 0 || player.playbackState == Player.STATE_ENDED) {
      persistCurrentProgressNow(exoPlayer)
      stopSelf()
    }
  }

  override fun onDestroy() {
    sleepTimerJob?.cancel()
    progressSyncJob?.cancel()
    val player = exoPlayer
    persistCurrentProgressNow(player)
    audioEqualizerManager.release()
    mediaSession?.run {
      this.player.removeListener(playerListener)
      this.player.release()
      release()
    }
    mediaSession = null
    exoPlayer = null
    PlaybackStateBridge.update {
      it.copy(isPlaying = false, isBuffering = false)
    }
    serviceScope.cancel()
    super.onDestroy()
  }

  private fun ensureNotificationChannel() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      val manager = getSystemService(NotificationManager::class.java) ?: return
      val existing = manager.getNotificationChannel(NOTIFICATION_CHANNEL_ID)
      if (existing == null) {
        val channel =
          NotificationChannel(
            NOTIFICATION_CHANNEL_ID,
            getString(R.string.playback_notification_channel_name),
            NotificationManager.IMPORTANCE_LOW,
          ).apply {
            description = getString(R.string.playback_notification_channel_desc)
            setShowBadge(false)
          }
        manager.createNotificationChannel(channel)
      }
    }
  }

  private val playerListener =
    object : Player.Listener {
      override fun onIsPlayingChanged(isPlaying: Boolean) {
        val player = exoPlayer ?: return
        PlaybackStateBridge.update {
          it.copy(
            isPlaying = isPlaying,
            positionMs = player.currentPosition.coerceAtLeast(0L),
            durationMs = player.duration.coerceAtLeast(0L),
            bufferedPositionMs = player.bufferedPosition.coerceAtLeast(0L),
          )
        }
        if (isPlaying) {
          startProgressTicker()
        } else {
          stopProgressTicker()
          persistCurrentProgressNow(player)
        }
      }

      override fun onPlaybackStateChanged(playbackState: Int) {
        val player = exoPlayer ?: return
        val buffering = playbackState == Player.STATE_BUFFERING
        PlaybackStateBridge.update {
          it.copy(
            isBuffering = buffering,
            durationMs = player.duration.coerceAtLeast(0L),
            positionMs = player.currentPosition.coerceAtLeast(0L),
            hasActiveMedia = player.mediaItemCount > 0 && playbackState != Player.STATE_IDLE,
          )
        }
        if (playbackState == Player.STATE_ENDED) {
          val recordId = extractRecordId(player.currentMediaItem)
          if (recordId != null) {
            serviceScope.launch(Dispatchers.IO) {
              runCatching {
                getRepositoryAsync()
                  .updatePlaybackState(
                    recordId = recordId,
                    positionMs = 0L,
                    durationMs = player.duration.coerceAtLeast(0L),
                    speed = player.playbackParameters.speed,
                  )
              }
            }
          }
          if (PlaybackStateBridge.snapshot.value.sleepTimerOption == SleepTimerOption.END_OF_MEDIA) {
            applySleepTimer(SleepTimerOption.OFF)
            player.pause()
            PlaybackStateBridge.update {
              it.copy(interruptionNote = "Minuteur « Fin du média » déclenché.")
            }
          }
        }
      }

      override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        val player = exoPlayer ?: return
        val recordId = extractRecordId(mediaItem)
        val mimeType = mediaItem?.localConfiguration?.mimeType
        val isAudioMime = mimeType?.startsWith("audio/") == true
        PlaybackStateBridge.update {
          it.copy(
            activeRecordId = recordId,
            title = mediaItem?.mediaMetadata?.title?.toString() ?: "",
            author = mediaItem?.mediaMetadata?.artist?.toString(),
            mediaUri = mediaItem?.localConfiguration?.uri?.toString(),
            artworkUri = mediaItem?.mediaMetadata?.artworkUri?.toString(),
            isAudioOnlyMedia = isAudioMime,
            hasActiveMedia = mediaItem != null,
            errorMessage = null,
          )
        }
        if (PlaybackStateBridge.snapshot.value.sleepTimerOption == SleepTimerOption.END_OF_MEDIA &&
          reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO
        ) {
          player.pause()
          applySleepTimer(SleepTimerOption.OFF)
        }
      }

      @Suppress("DEPRECATION")
      override fun onVideoSizeChanged(videoSize: VideoSize) {
        val geometry =
          PlaybackGeometryCalculator.computeVideoGeometry(
            width = videoSize.width,
            height = videoSize.height,
            unappliedRotationDegrees = videoSize.unappliedRotationDegrees,
            pixelWidthHeightRatio = videoSize.pixelWidthHeightRatio,
          )
        PlaybackStateBridge.update {
          it.copy(
            videoGeometry = geometry,
            isAudioOnlyMedia = videoSize.width <= 0 || videoSize.height <= 0,
          )
        }
      }

      override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
        PlaybackStateBridge.update {
          it.copy(playbackSpeed = playbackParameters.speed)
        }
      }

      override fun onAudioSessionIdChanged(audioSessionId: Int) {
        if (audioSessionId != C.AUDIO_SESSION_ID_UNSET && audioSessionId > 0) {
          audioEqualizerManager.attachToAudioSession(
            audioSessionId = audioSessionId,
            config = PlaybackStateBridge.snapshot.value.equalizerConfig,
          )
        }
      }

      override fun onCues(cueGroup: CueGroup) {
        val lines = cueGroup.cues.mapNotNull { cue -> cue.text?.toString()?.trim()?.takeIf { it.isNotEmpty() } }
        PlaybackStateBridge.updateCues(lines)
      }

      override fun onTracksChanged(tracks: Tracks) {
        val subtitleOptions = mutableListOf<SubtitleTrackOption>()
        tracks.groups.forEachIndexed { groupIdx, group ->
          if (group.type == C.TRACK_TYPE_TEXT) {
            for (trackIdx in 0 until group.length) {
              val format = group.getTrackFormat(trackIdx)
              val lang = format.language?.takeIf { it.isNotBlank() && it != C.LANGUAGE_UNDETERMINED }
              val label =
                format.label?.takeIf { it.isNotBlank() }
                  ?: lang?.let { java.util.Locale.forLanguageTag(it).displayLanguage.replaceFirstChar { ch -> ch.uppercase() } }
                  ?: "Sous-titres ${subtitleOptions.size + 1}"
              subtitleOptions.add(
                SubtitleTrackOption(
                  groupIndex = groupIdx,
                  trackIndex = trackIdx,
                  id = format.id ?: "$groupIdx:$trackIdx",
                  label = label,
                  language = lang,
                  isSelected = group.isTrackSelected(trackIdx),
                  isSupported = group.isTrackSupported(trackIdx),
                )
              )
            }
          }
        }
        val hasAudio = tracks.groups.any { it.type == C.TRACK_TYPE_AUDIO && it.isSelected }
        val hasVideo = tracks.groups.any { it.type == C.TRACK_TYPE_VIDEO && it.isSelected }
        PlaybackStateBridge.update {
          it.copy(
            subtitleTracks = subtitleOptions,
            isAudioOnlyMedia = if (hasAudio && !hasVideo) true else it.isAudioOnlyMedia,
          )
        }
      }

      override fun onPlaybackSuppressionReasonChanged(playbackSuppressionReason: Int) {
        val player = exoPlayer ?: return
        when (playbackSuppressionReason) {
          Player.PLAYBACK_SUPPRESSION_REASON_TRANSIENT_AUDIO_FOCUS_LOSS -> {
            interruptionState =
              AudioInterruptionPolicy.reduce(
                current = interruptionState,
                event = AudioInterruptionEvent.TRANSIENT_LOSS,
                wasActivelyPlaying = player.playWhenReady,
              )
            persistCurrentProgressNow(player)
            PlaybackStateBridge.update { it.copy(interruptionNote = interruptionState.statusNote) }
          }
          Player.PLAYBACK_SUPPRESSION_REASON_UNSUITABLE_AUDIO_OUTPUT -> {
            interruptionState =
              AudioInterruptionPolicy.reduce(
                current = interruptionState,
                event = AudioInterruptionEvent.AUDIO_BECOMING_NOISY,
                wasActivelyPlaying = false,
              )
            PlaybackStateBridge.update { it.copy(interruptionNote = interruptionState.statusNote) }
          }
          Player.PLAYBACK_SUPPRESSION_REASON_NONE -> {
            if (interruptionState.isPausedByInterruption || interruptionState.shouldResumeWhenFocusReturns) {
              interruptionState =
                AudioInterruptionPolicy.reduce(
                  current = interruptionState,
                  event = AudioInterruptionEvent.FOCUS_GAINED,
                  wasActivelyPlaying = false,
                )
              PlaybackStateBridge.update { it.copy(interruptionNote = interruptionState.statusNote) }
              scheduleClearInterruptionNote()
            }
          }
        }
      }

      override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
        val player = exoPlayer ?: return
        when (reason) {
          Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY -> {
            interruptionState =
              AudioInterruptionPolicy.reduce(
                current = interruptionState,
                event = AudioInterruptionEvent.AUDIO_BECOMING_NOISY,
                wasActivelyPlaying = false,
              )
            persistCurrentProgressNow(player)
            PlaybackStateBridge.update { it.copy(interruptionNote = interruptionState.statusNote) }
          }
          Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS -> {
            interruptionState =
              AudioInterruptionPolicy.reduce(
                current = interruptionState,
                event = AudioInterruptionEvent.PERMANENT_LOSS,
                wasActivelyPlaying = false,
              )
            persistCurrentProgressNow(player)
            PlaybackStateBridge.update { it.copy(interruptionNote = interruptionState.statusNote) }
          }
          Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST -> {
            if (playWhenReady && interruptionState.isPausedByInterruption) {
              interruptionState = AudioInterruptionState()
              PlaybackStateBridge.update { it.copy(interruptionNote = null) }
            }
          }
        }
      }

      override fun onPlayerError(error: PlaybackException) {
        PlaybackStateBridge.update {
          it.copy(
            isPlaying = false,
            isBuffering = false,
            errorMessage =
              "Erreur de lecture (${error.errorCodeName}) : le fichier local ou lien original reste intact.",
          )
        }
      }
    }

  private fun scheduleClearInterruptionNote() {
    serviceScope.launch {
      delay(3_500L)
      if (!interruptionState.isPausedByInterruption) {
        PlaybackStateBridge.update { it.copy(interruptionNote = null) }
      }
    }
  }

  private fun startProgressTicker() {
    if (progressSyncJob?.isActive == true) return
    progressSyncJob =
      serviceScope.launch {
        while (isActive) {
          val player = exoPlayer ?: break
          val pos = player.currentPosition.coerceAtLeast(0L)
          val dur = player.duration.coerceAtLeast(0L)
          PlaybackStateBridge.update {
            it.copy(
              positionMs = pos,
              durationMs = dur,
              bufferedPositionMs = player.bufferedPosition.coerceAtLeast(0L),
            )
          }
          val now = System.currentTimeMillis()
          if (now - lastPersistedAtMs >= 5_000L) {
            lastPersistedAtMs = now
            persistCurrentProgressNow(player)
          }
          delay(500L)
        }
      }
  }

  private fun stopProgressTicker() {
    progressSyncJob?.cancel()
    progressSyncJob = null
  }

  private fun persistCurrentProgressNow(player: Player?) {
    if (player == null) return
    val recordId = extractRecordId(player.currentMediaItem) ?: return
    val positionMs = player.currentPosition.coerceAtLeast(0L)
    val durationMs = player.duration.coerceAtLeast(0L)
    val speed = player.playbackParameters.speed
    serviceScope.launch(Dispatchers.IO) {
      runCatching {
        getRepositoryAsync().updatePlaybackState(recordId, positionMs, durationMs, speed)
      }
    }
  }

  private fun applySleepTimer(option: SleepTimerOption) {
    sleepTimerJob?.cancel()
    sleepTimerJob = null
    if (option == SleepTimerOption.OFF) {
      PlaybackStateBridge.update {
        it.copy(sleepTimerOption = SleepTimerOption.OFF, sleepTimerRemainingMs = null)
      }
      return
    }
    if (option == SleepTimerOption.END_OF_MEDIA) {
      PlaybackStateBridge.update {
        it.copy(sleepTimerOption = SleepTimerOption.END_OF_MEDIA, sleepTimerRemainingMs = null)
      }
      return
    }
    var remainingMs = option.durationMs
    PlaybackStateBridge.update {
      it.copy(sleepTimerOption = option, sleepTimerRemainingMs = remainingMs)
    }
    sleepTimerJob =
      serviceScope.launch {
        while (remainingMs > 0L && isActive) {
          delay(1_000L)
          remainingMs = (remainingMs - 1_000L).coerceAtLeast(0L)
          PlaybackStateBridge.update {
            it.copy(sleepTimerRemainingMs = remainingMs)
          }
        }
        if (isActive) {
          exoPlayer?.pause()
          PlaybackStateBridge.update {
            it.copy(
              sleepTimerOption = SleepTimerOption.OFF,
              sleepTimerRemainingMs = null,
              interruptionNote = "Minuteur expiré : lecture mise en pause.",
            )
          }
        }
      }
  }

  private fun stopPlaybackAndService(clearActiveMedia: Boolean) {
    sleepTimerJob?.cancel()
    progressSyncJob?.cancel()
    val player = exoPlayer
    persistCurrentProgressNow(player)
    if (player != null) {
      player.stop()
      if (clearActiveMedia) {
        player.clearMediaItems()
      }
    }
    interruptionState = AudioInterruptionState()
    PlaybackStateBridge.reset()
    stopForeground(STOP_FOREGROUND_REMOVE)
    stopSelf()
  }

  companion object {
    const val NOTIFICATION_CHANNEL_ID = "achourius_playback_channel"
    const val NOTIFICATION_ID = 4201
    const val REQUEST_CODE_SESSION_ACTIVITY = 4202
    const val EXTRA_OPEN_PLAYER = "com.example.player.EXTRA_OPEN_PLAYER"

    const val ACTION_STOP_PLAYBACK = "com.example.player.ACTION_STOP_PLAYBACK"
    const val ACTION_SET_SLEEP_TIMER = "com.example.player.ACTION_SET_SLEEP_TIMER"
    const val EXTRA_SLEEP_TIMER_OPTION = "sleep_timer_option"
    const val ACTION_SET_EQUALIZER = "com.example.player.ACTION_SET_EQUALIZER"
    const val EXTRA_EQ_ENABLED = "eq_enabled"
    const val EXTRA_EQ_PRESET = "eq_preset"
    const val EXTRA_EQ_BANDS = "eq_bands"
    const val EXTRA_EQ_BASS_BOOST = "eq_bass_boost"
    const val EXTRA_EQ_LOUDNESS = "eq_loudness"

    private const val MEDIA_ID_PREFIX = "record:"

    fun extractRecordId(mediaItem: MediaItem?): Long? {
      val id = mediaItem?.mediaId ?: return null
      return id.removePrefix(MEDIA_ID_PREFIX).toLongOrNull()
    }

    fun buildMediaItem(request: PlaybackLaunchRequest): MediaItem {
      val metadataBuilder =
        MediaMetadata.Builder()
          .setTitle(request.title)
          .setArtist(request.author ?: "Achourius Downloader")
      request.artworkUri?.takeIf { it.isNotBlank() }?.let { art ->
        runCatching { art.toUri() }.getOrNull()?.let { metadataBuilder.setArtworkUri(it) }
      }
      val builder =
        MediaItem.Builder()
          .setMediaId("$MEDIA_ID_PREFIX${request.recordId}")
          .setUri(request.mediaUri)
          .setMediaMetadata(metadataBuilder.build())

      request.mimeType?.takeIf { it.isNotBlank() }?.let { mime ->
        builder.setMimeType(mime)
      } ?: run {
        if (request.mediaUri.contains(".m3u8", ignoreCase = true)) {
          builder.setMimeType(MimeTypes.APPLICATION_M3U8)
        }
      }

      request.externalSubtitleUri?.takeIf { it.isNotBlank() }?.let { subStr ->
        val subUri = subStr.toUri()
        val lower = subStr.lowercase()
        val subMime =
          when {
            lower.endsWith(".vtt") -> MimeTypes.TEXT_VTT
            lower.endsWith(".ass") || lower.endsWith(".ssa") -> MimeTypes.TEXT_SSA
            else -> MimeTypes.APPLICATION_SUBRIP
          }
        val subtitleConfig =
          MediaItem.SubtitleConfiguration.Builder(subUri)
            .setMimeType(subMime)
            .setLabel("Sous-titres externes")
            .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
            .build()
        builder.setSubtitleConfigurations(listOf(subtitleConfig))
      }

      return builder.build()
    }

    fun configureSubtitlePreferences(
      currentParams: TrackSelectionParameters,
      enabled: Boolean,
      selectedTrack: SubtitleTrackOption? = null,
    ): TrackSelectionParameters {
      val builder = currentParams.buildUpon()
      if (!enabled) {
        builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
      } else {
        builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
        if (selectedTrack?.language != null) {
          builder.setPreferredTextLanguage(selectedTrack.language)
        }
      }
      return builder.build()
    }
  }
}
