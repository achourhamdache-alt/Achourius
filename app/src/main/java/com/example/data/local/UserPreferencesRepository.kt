package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.model.AppThemeMode
import com.example.model.BackupScheduleFrequency
import com.example.model.HistoryViewMode
import com.example.model.PreferredQuality
import com.example.model.UserAgentMode
import com.example.player.AudioEqualizerConfig
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore: DataStore<Preferences> by
  preferencesDataStore(name = "achourius_preferences")

@JsonClass(generateAdapter = true)
data class UserSettings(
  val preferredQuality: PreferredQuality = PreferredQuality.HIGHEST,
  val wifiOnly: Boolean = false,
  val autoClipboardDetect: Boolean = true,
  val userAgentMode: UserAgentMode = UserAgentMode.MOBILE,
  val darkTheme: Boolean = true,
  val themeMode: AppThemeMode = if (darkTheme) AppThemeMode.DARK else AppThemeMode.LIGHT,
  val keepScreenOnDuringVideo: Boolean = true,
  val subtitlesEnabled: Boolean = true,
  val defaultPlaybackSpeed: Float = 1.0f,
  val backgroundAudioPlayback: Boolean = true,
  val autoResumeOnReconnect: Boolean = true,
  val minFreeStorageMb: Int = 500,
  val dataSaverEnabled: Boolean = false,
  val monthlyDataLimitMb: Int = 2048,
  val scheduledBackupFrequency: BackupScheduleFrequency = BackupScheduleFrequency.DAILY,
  val lastScheduledBackupAt: Long = 0L,
  val equalizerConfig: AudioEqualizerConfig = AudioEqualizerConfig(),
  val historyViewMode: HistoryViewMode = HistoryViewMode.HYBRID,
)

@JsonClass(generateAdapter = true)
data class BackupUserSettings(
  val preferredQuality: String = PreferredQuality.HIGHEST.name,
  val wifiOnly: Boolean = false,
  val autoClipboardDetect: Boolean = true,
  val userAgentMode: String = UserAgentMode.MOBILE.name,
  val darkTheme: Boolean = true,
  val themeMode: String? = null,
  val keepScreenOnDuringVideo: Boolean = true,
  val subtitlesEnabled: Boolean = true,
  val defaultPlaybackSpeed: Float = 1.0f,
  val backgroundAudioPlayback: Boolean = true,
  val autoResumeOnReconnect: Boolean = true,
  val minFreeStorageMb: Int = 500,
  val dataSaverEnabled: Boolean = false,
  val monthlyDataLimitMb: Int = 2048,
  val scheduledBackupFrequency: String = BackupScheduleFrequency.DAILY.name,
  val lastScheduledBackupAt: Long = 0L,
  val equalizerConfig: AudioEqualizerConfig? = null,
  val historyViewMode: String? = null,
) {
  fun toUserSettings(): UserSettings {
    val resolvedThemeMode = AppThemeMode.fromName(themeMode, fallbackDarkTheme = darkTheme)
    return UserSettings(
      preferredQuality = PreferredQuality.fromName(preferredQuality),
      wifiOnly = wifiOnly,
      autoClipboardDetect = autoClipboardDetect,
      userAgentMode = UserAgentMode.fromName(userAgentMode),
      darkTheme = resolvedThemeMode != AppThemeMode.LIGHT,
      themeMode = resolvedThemeMode,
      keepScreenOnDuringVideo = keepScreenOnDuringVideo,
      subtitlesEnabled = subtitlesEnabled,
      defaultPlaybackSpeed = defaultPlaybackSpeed.coerceIn(0.5f, 2.0f),
      backgroundAudioPlayback = backgroundAudioPlayback,
      autoResumeOnReconnect = autoResumeOnReconnect,
      minFreeStorageMb = minFreeStorageMb.coerceIn(100, 10_240),
      dataSaverEnabled = dataSaverEnabled,
      monthlyDataLimitMb = monthlyDataLimitMb.coerceIn(100, 102_400),
      scheduledBackupFrequency = BackupScheduleFrequency.fromName(scheduledBackupFrequency),
      lastScheduledBackupAt = lastScheduledBackupAt.coerceAtLeast(0L),
      equalizerConfig = (equalizerConfig ?: AudioEqualizerConfig()).normalized(),
      historyViewMode = HistoryViewMode.fromName(historyViewMode),
    )
  }

  companion object {
    fun from(settings: UserSettings): BackupUserSettings =
      BackupUserSettings(
        preferredQuality = settings.preferredQuality.name,
        wifiOnly = settings.wifiOnly,
        autoClipboardDetect = settings.autoClipboardDetect,
        userAgentMode = settings.userAgentMode.name,
        darkTheme = settings.themeMode != AppThemeMode.LIGHT,
        themeMode = settings.themeMode.name,
        keepScreenOnDuringVideo = settings.keepScreenOnDuringVideo,
        subtitlesEnabled = settings.subtitlesEnabled,
        defaultPlaybackSpeed = settings.defaultPlaybackSpeed,
        backgroundAudioPlayback = settings.backgroundAudioPlayback,
        autoResumeOnReconnect = settings.autoResumeOnReconnect,
        minFreeStorageMb = settings.minFreeStorageMb,
        dataSaverEnabled = settings.dataSaverEnabled,
        monthlyDataLimitMb = settings.monthlyDataLimitMb,
        scheduledBackupFrequency = settings.scheduledBackupFrequency.name,
        lastScheduledBackupAt = settings.lastScheduledBackupAt,
        equalizerConfig = settings.equalizerConfig.normalized(),
        historyViewMode = settings.historyViewMode.name,
      )
  }
}

class UserPreferencesRepository(private val context: Context) {
  private object Keys {
    val PREFERRED_QUALITY = stringPreferencesKey("preferred_quality")
    val WIFI_ONLY = booleanPreferencesKey("wifi_only")
    val AUTO_CLIPBOARD = booleanPreferencesKey("auto_clipboard")
    val USER_AGENT_MODE = stringPreferencesKey("user_agent_mode")
    val DARK_THEME = booleanPreferencesKey("dark_theme")
    val THEME_MODE = stringPreferencesKey("theme_mode")
    val KEEP_SCREEN_ON = booleanPreferencesKey("keep_screen_on_video")
    val SUBTITLES_ENABLED = booleanPreferencesKey("subtitles_enabled")
    val DEFAULT_PLAYBACK_SPEED = floatPreferencesKey("default_playback_speed")
    val BACKGROUND_AUDIO = booleanPreferencesKey("background_audio_playback")
    val AUTO_RESUME_ON_RECONNECT = booleanPreferencesKey("auto_resume_on_reconnect")
    val MIN_FREE_STORAGE_MB = intPreferencesKey("min_free_storage_mb")
    val DATA_SAVER_ENABLED = booleanPreferencesKey("data_saver_enabled")
    val MONTHLY_DATA_LIMIT_MB = intPreferencesKey("monthly_data_limit_mb")
    val SCHEDULED_BACKUP_FREQUENCY = stringPreferencesKey("scheduled_backup_frequency")
    val LAST_SCHEDULED_BACKUP_AT = longPreferencesKey("last_scheduled_backup_at")
    val EQUALIZER_CONFIG_JSON = stringPreferencesKey("equalizer_config_json")
    val HISTORY_VIEW_MODE = stringPreferencesKey("history_view_mode")
  }

  private val moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
  private val eqAdapter = moshi.adapter(AudioEqualizerConfig::class.java)

  val settingsFlow: Flow<UserSettings> =
    context.settingsDataStore.data.map { prefs ->
      val legacyDark = prefs[Keys.DARK_THEME] ?: true
      val resolvedTheme = AppThemeMode.fromName(prefs[Keys.THEME_MODE], fallbackDarkTheme = legacyDark)
      val eqConfig =
        prefs[Keys.EQUALIZER_CONFIG_JSON]?.let { json ->
          runCatching { eqAdapter.fromJson(json) }.getOrNull()?.normalized()
        } ?: AudioEqualizerConfig()

      UserSettings(
        preferredQuality = PreferredQuality.fromName(prefs[Keys.PREFERRED_QUALITY]),
        wifiOnly = prefs[Keys.WIFI_ONLY] ?: false,
        autoClipboardDetect = prefs[Keys.AUTO_CLIPBOARD] ?: true,
        userAgentMode = UserAgentMode.fromName(prefs[Keys.USER_AGENT_MODE]),
        darkTheme = resolvedTheme != AppThemeMode.LIGHT,
        themeMode = resolvedTheme,
        keepScreenOnDuringVideo = prefs[Keys.KEEP_SCREEN_ON] ?: true,
        subtitlesEnabled = prefs[Keys.SUBTITLES_ENABLED] ?: true,
        defaultPlaybackSpeed = (prefs[Keys.DEFAULT_PLAYBACK_SPEED] ?: 1.0f).coerceIn(0.5f, 2.0f),
        backgroundAudioPlayback = prefs[Keys.BACKGROUND_AUDIO] ?: true,
        autoResumeOnReconnect = prefs[Keys.AUTO_RESUME_ON_RECONNECT] ?: true,
        minFreeStorageMb = (prefs[Keys.MIN_FREE_STORAGE_MB] ?: 500).coerceIn(100, 10_240),
        dataSaverEnabled = prefs[Keys.DATA_SAVER_ENABLED] ?: false,
        monthlyDataLimitMb = (prefs[Keys.MONTHLY_DATA_LIMIT_MB] ?: 2048).coerceIn(100, 102_400),
        scheduledBackupFrequency =
          BackupScheduleFrequency.fromName(prefs[Keys.SCHEDULED_BACKUP_FREQUENCY]),
        lastScheduledBackupAt = (prefs[Keys.LAST_SCHEDULED_BACKUP_AT] ?: 0L).coerceAtLeast(0L),
        equalizerConfig = eqConfig,
        historyViewMode = HistoryViewMode.fromName(prefs[Keys.HISTORY_VIEW_MODE]),
      )
    }

  suspend fun getCurrentSettingsSnapshot(): UserSettings = settingsFlow.first()

  suspend fun restoreSettings(backupSettings: BackupUserSettings) {
    val validated = backupSettings.toUserSettings()
    context.settingsDataStore.edit { prefs ->
      prefs[Keys.PREFERRED_QUALITY] = validated.preferredQuality.name
      prefs[Keys.WIFI_ONLY] = validated.wifiOnly
      prefs[Keys.AUTO_CLIPBOARD] = validated.autoClipboardDetect
      prefs[Keys.USER_AGENT_MODE] = validated.userAgentMode.name
      prefs[Keys.DARK_THEME] = validated.darkTheme
      prefs[Keys.THEME_MODE] = validated.themeMode.name
      prefs[Keys.KEEP_SCREEN_ON] = validated.keepScreenOnDuringVideo
      prefs[Keys.SUBTITLES_ENABLED] = validated.subtitlesEnabled
      prefs[Keys.DEFAULT_PLAYBACK_SPEED] = validated.defaultPlaybackSpeed
      prefs[Keys.BACKGROUND_AUDIO] = validated.backgroundAudioPlayback
      prefs[Keys.AUTO_RESUME_ON_RECONNECT] = validated.autoResumeOnReconnect
      prefs[Keys.MIN_FREE_STORAGE_MB] = validated.minFreeStorageMb
      prefs[Keys.DATA_SAVER_ENABLED] = validated.dataSaverEnabled
      prefs[Keys.MONTHLY_DATA_LIMIT_MB] = validated.monthlyDataLimitMb
      prefs[Keys.SCHEDULED_BACKUP_FREQUENCY] = validated.scheduledBackupFrequency.name
      prefs[Keys.LAST_SCHEDULED_BACKUP_AT] = validated.lastScheduledBackupAt
      prefs[Keys.EQUALIZER_CONFIG_JSON] = eqAdapter.toJson(validated.equalizerConfig)
      prefs[Keys.HISTORY_VIEW_MODE] = validated.historyViewMode.name
    }
  }

  suspend fun setPreferredQuality(quality: PreferredQuality) {
    context.settingsDataStore.edit { it[Keys.PREFERRED_QUALITY] = quality.name }
  }

  suspend fun setWifiOnly(enabled: Boolean) {
    context.settingsDataStore.edit { it[Keys.WIFI_ONLY] = enabled }
  }

  suspend fun setAutoClipboardDetect(enabled: Boolean) {
    context.settingsDataStore.edit { it[Keys.AUTO_CLIPBOARD] = enabled }
  }

  suspend fun setUserAgentMode(mode: UserAgentMode) {
    context.settingsDataStore.edit { it[Keys.USER_AGENT_MODE] = mode.name }
  }

  suspend fun setDarkTheme(enabled: Boolean) {
    val nextMode = if (enabled) AppThemeMode.DARK else AppThemeMode.LIGHT
    setThemeMode(nextMode)
  }

  suspend fun setThemeMode(mode: AppThemeMode) {
    context.settingsDataStore.edit {
      it[Keys.THEME_MODE] = mode.name
      it[Keys.DARK_THEME] = mode != AppThemeMode.LIGHT
    }
  }

  suspend fun setKeepScreenOnDuringVideo(enabled: Boolean) {
    context.settingsDataStore.edit { it[Keys.KEEP_SCREEN_ON] = enabled }
  }

  suspend fun setSubtitlesEnabled(enabled: Boolean) {
    context.settingsDataStore.edit { it[Keys.SUBTITLES_ENABLED] = enabled }
  }

  suspend fun setDefaultPlaybackSpeed(speed: Float) {
    context.settingsDataStore.edit { it[Keys.DEFAULT_PLAYBACK_SPEED] = speed.coerceIn(0.5f, 2.0f) }
  }

  suspend fun setBackgroundAudioPlayback(enabled: Boolean) {
    context.settingsDataStore.edit { it[Keys.BACKGROUND_AUDIO] = enabled }
  }

  suspend fun setAutoResumeOnReconnect(enabled: Boolean) {
    context.settingsDataStore.edit { it[Keys.AUTO_RESUME_ON_RECONNECT] = enabled }
  }

  suspend fun setMinFreeStorageMb(mb: Int) {
    context.settingsDataStore.edit { it[Keys.MIN_FREE_STORAGE_MB] = mb.coerceIn(100, 10_240) }
  }

  suspend fun setDataSaverEnabled(enabled: Boolean) {
    context.settingsDataStore.edit { it[Keys.DATA_SAVER_ENABLED] = enabled }
  }

  suspend fun setMonthlyDataLimitMb(mb: Int) {
    context.settingsDataStore.edit { it[Keys.MONTHLY_DATA_LIMIT_MB] = mb.coerceIn(100, 102_400) }
  }

  suspend fun setScheduledBackupFrequency(frequency: BackupScheduleFrequency) {
    context.settingsDataStore.edit { it[Keys.SCHEDULED_BACKUP_FREQUENCY] = frequency.name }
  }

  suspend fun markScheduledBackupCompleted(timestampMs: Long = System.currentTimeMillis()) {
    context.settingsDataStore.edit { it[Keys.LAST_SCHEDULED_BACKUP_AT] = timestampMs }
  }

  suspend fun setEqualizerConfig(config: AudioEqualizerConfig) {
    context.settingsDataStore.edit { it[Keys.EQUALIZER_CONFIG_JSON] = eqAdapter.toJson(config.normalized()) }
  }

  suspend fun setHistoryViewMode(mode: HistoryViewMode) {
    context.settingsDataStore.edit { it[Keys.HISTORY_VIEW_MODE] = mode.name }
  }
}
