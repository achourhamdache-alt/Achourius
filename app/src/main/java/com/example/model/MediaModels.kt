package com.example.model

enum class PlatformType(
  val displayName: String,
  val shortTag: String,
  val sampleHint: String,
) {
  YOUTUBE("YouTube", "YT", "youtube.com, youtu.be, Shorts"),
  FACEBOOK("Facebook", "FB", "facebook.com, fb.watch, Reels"),
  INSTAGRAM("Instagram", "IG", "instagram.com/reel, /p, /tv"),
  THREADS("Threads", "TH", "threads.net, threads.com"),
  X_TWITTER("X (Twitter)", "X", "x.com, twitter.com, t.co"),
  PINTEREST("Pinterest", "PIN", "pinterest.com/pin, pin.it"),
  DIRECT("Lien direct", "DIR", "MP4, WebM, M4A, MP3, JPG, PNG"),
  GENERIC_WEB("Page Web", "WEB", "Médias HTML5 / OpenGraph");

  companion object {
    fun fromName(value: String?): PlatformType =
      entries.firstOrNull { it.name == value } ?: GENERIC_WEB
  }
}

enum class DownloadStatus(val label: String) {
  ANALYZED("Analysé"),
  QUEUED("En file"),
  ANALYZING("Analyse"),
  DOWNLOADING("Téléchargement"),
  PAUSED("En pause"),
  COMPLETED("Terminé"),
  FAILED("Échec"),
  AUTH_REQUIRED("Connexion requise"),
  DRM_BLOCKED("Protégé DRM"),
  PRIVATE_UNAVAILABLE("Privé / Indisponible"),
  NETWORK_ERROR("Erreur réseau");

  val isTerminalFailureOrBlocked: Boolean
    get() =
      this == FAILED ||
        this == AUTH_REQUIRED ||
        this == DRM_BLOCKED ||
        this == PRIVATE_UNAVAILABLE ||
        this == NETWORK_ERROR

  val isActiveNow: Boolean
    get() = this == ANALYZING || this == DOWNLOADING

  val isWaiting: Boolean
    get() = this == QUEUED || this == PAUSED

  val isActive: Boolean
    get() = this == QUEUED || this == ANALYZING || this == DOWNLOADING

  companion object {
    fun fromName(value: String?): DownloadStatus =
      entries.firstOrNull { it.name == value } ?: FAILED
  }
}

enum class DownloadPriority(val level: Int, val label: String) {
  LOW(0, "Basse"),
  NORMAL(1, "Normale"),
  HIGH(2, "Haute"),
  URGENT(3, "Urgente");

  fun nextCycled(): DownloadPriority =
    when (this) {
      LOW -> NORMAL
      NORMAL -> HIGH
      HIGH -> URGENT
      URGENT -> LOW
    }

  companion object {
    fun fromLevel(level: Int): DownloadPriority =
      entries.firstOrNull { it.level == level } ?: NORMAL
  }
}

enum class FailureCategory(val label: String) {
  NONE("Aucun"),
  NETWORK("Problème réseau"),
  TECHNICAL("Erreur technique"),
  PRIVATE_CONTENT("Contenu privé"),
  ACCESS_RESTRICTED("Restriction d'accès"),
  DRM_PROTECTED("Protection DRM");

  companion object {
    fun fromName(value: String?): FailureCategory =
      entries.firstOrNull { it.name == value } ?: NONE
  }
}

enum class PreferredQuality(val label: String) {
  HIGHEST("Qualité maximale"),
  BALANCED_720P("Équilibrée (720p)"),
  AUDIO_ONLY("Audio uniquement");

  companion object {
    fun fromName(value: String?): PreferredQuality =
      entries.firstOrNull { it.name == value } ?: HIGHEST
  }
}

enum class UserAgentMode(val label: String) {
  MOBILE("Mobile (Android)"),
  DESKTOP("Bureau (Desktop)");

  companion object {
    fun fromName(value: String?): UserAgentMode =
      entries.firstOrNull { it.name == value } ?: MOBILE
  }
}

enum class AppThemeMode(val label: String) {
  LIGHT("Clair"),
  DARK("Sombre"),
  AMOLED("AMOLED");

  fun nextCycled(): AppThemeMode =
    when (this) {
      LIGHT -> DARK
      DARK -> AMOLED
      AMOLED -> LIGHT
    }

  companion object {
    fun fromName(value: String?, fallbackDarkTheme: Boolean = true): AppThemeMode =
      entries.firstOrNull { it.name == value }
        ?: if (fallbackDarkTheme) DARK else LIGHT
  }
}

data class MediaVariant(
  val id: String,
  val label: String,
  val quality: String,
  val mimeType: String,
  val extension: String,
  val url: String,
  val estimatedBytes: Long = -1L,
  val isAudioOnly: Boolean = false,
  val isProgressive: Boolean = true,
  val sourceMethod: String = "Public",
  val headers: Map<String, String> = emptyMap(),
)

data class ExtractedMedia(
  val originalUrl: String,
  val canonicalUrl: String,
  val platform: PlatformType,
  val title: String,
  val description: String? = null,
  val author: String? = null,
  val publishedAt: String? = null,
  val thumbnailUrl: String? = null,
  val durationSeconds: Long? = null,
  val variants: List<MediaVariant>,
  val extractionNotes: String? = null,
)

sealed class ExtractionResult {
  data class Success(val media: ExtractedMedia) : ExtractionResult()

  data class RequiresAuthorization(
    val originalUrl: String,
    val canonicalUrl: String,
    val platform: PlatformType,
    val title: String?,
    val thumbnailUrl: String?,
    val detail: String,
    val description: String? = null,
    val author: String? = null,
    val publishedAt: String? = null,
  ) : ExtractionResult()

  data class DrmProtected(
    val originalUrl: String,
    val canonicalUrl: String,
    val platform: PlatformType,
    val title: String?,
    val thumbnailUrl: String?,
    val detail: String,
    val description: String? = null,
    val author: String? = null,
    val publishedAt: String? = null,
  ) : ExtractionResult()

  data class PrivateOrUnavailable(
    val originalUrl: String,
    val canonicalUrl: String,
    val platform: PlatformType,
    val detail: String,
  ) : ExtractionResult()

  data class NetworkError(
    val originalUrl: String,
    val platform: PlatformType,
    val detail: String,
  ) : ExtractionResult()

  data class TechnicalError(
    val originalUrl: String,
    val canonicalUrl: String,
    val platform: PlatformType,
    val title: String?,
    val thumbnailUrl: String?,
    val detail: String,
    val description: String? = null,
    val author: String? = null,
    val publishedAt: String? = null,
  ) : ExtractionResult()
}
