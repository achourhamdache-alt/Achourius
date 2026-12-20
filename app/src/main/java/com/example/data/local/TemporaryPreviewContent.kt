package com.example.data.local

import android.content.Context
import androidx.annotation.DrawableRes
import com.example.R
import com.example.model.CollectionKind
import com.example.model.DownloadPriority
import com.example.model.DownloadStatus
import com.example.model.FailureCategory
import com.example.model.PlatformType

/**
 * In-memory temporary preview dataset used strictly for visual inspection.
 * Never written to Room, never backed up to disk, and uses negative IDs so it
 * can never collide with real user records.
 */
data class TemporaryPreviewDataset(
  val records: List<DownloadRecordEntity>,
  val playlists: List<PlaylistWithCount>,
  val playlistRecordIds: Map<Long, Set<Long>>,
)

object TemporaryPreviewContent {
  const val PREVIEW_RECORD_ID_PREFIX = -1000L
  const val PREVIEW_PLAYLIST_ID_PREFIX = -2000L

  fun isPreviewId(id: Long): Boolean = id < 0L

  private fun drawableUri(context: Context, @DrawableRes resId: Int): String =
    "android.resource://${context.packageName}/$resId"

  fun build(context: Context, nowMs: Long = System.currentTimeMillis()): TemporaryPreviewDataset {
    val min = 60_000L
    val hour = 3_600_000L
    val day = 86_400_000L

    val sunsetThumb = drawableUri(context, R.drawable.img_demo_sunset_landscape_1797763365550)
    val studioThumb = drawableUri(context, R.drawable.img_demo_music_studio_1797763365875)
    val cityThumb = drawableUri(context, R.drawable.img_demo_city_night_1797763365558)
    val bannerThumb = drawableUri(context, R.drawable.img_studio_banner_1797166800305)

    val records =
      listOf(
        DownloadRecordEntity(
          id = -1001L,
          originalUrl = "https://www.youtube.com/watch?v=demo_sunset_4k",
          platform = PlatformType.YOUTUBE.name,
          title = "Coucher de soleil automnal dans les Alpes — Timelapse 4K",
          description =
            "Séquence panoramique filmée au crépuscule avec brume de vallée, reflets ambrés et transition vers la nuit étoilée. Idéal pour tester l'affichage immersif et la lecture haute définition.",
          author = "Atelier Horizon",
          publishedAt = "18 déc. 2026",
          thumbnailUrl = sunsetThumb,
          qualityLabel = "1080p MP4",
          mimeType = "video/mp4",
          status = DownloadStatus.COMPLETED.name,
          priority = DownloadPriority.HIGH.level,
          sortOrder = 1L,
          isFavorite = true,
          progressPercent = 100,
          downloadedBytes = 148_900_000L,
          totalBytes = 148_900_000L,
          localContentUri = null,
          localFileName = "coucher_soleil_alpes_1080p.mp4",
          lastPlaybackPositionMs = 255_000L,
          lastDurationMs = 768_000L,
          createdAt = nowMs - (2 * hour),
          updatedAt = nowMs - (35 * min),
        ),
        DownloadRecordEntity(
          id = -1002L,
          originalUrl = "https://www.instagram.com/reel/demo_city_rain/",
          platform = PlatformType.INSTAGRAM.name,
          title = "Balade nocturne sous la pluie — Lumières ambrées",
          description =
            "Reel urbain tourné à la main avec reflets violets sur les pavés humides et ambiance crépusculaire.",
          author = "@studio.nocturne",
          publishedAt = "19 déc. 2026",
          thumbnailUrl = cityThumb,
          qualityLabel = "1080p Reel",
          mimeType = "video/mp4",
          status = DownloadStatus.DOWNLOADING.name,
          priority = DownloadPriority.URGENT.level,
          sortOrder = 2L,
          progressPercent = 64,
          downloadedBytes = 27_400_000L,
          totalBytes = 42_800_000L,
          lastDurationMs = 95_000L,
          createdAt = nowMs - (45 * min),
          updatedAt = nowMs - (4 * min),
        ),
        DownloadRecordEntity(
          id = -1003L,
          originalUrl = "https://www.youtube.com/watch?v=demo_analog_mix",
          platform = PlatformType.YOUTUBE.name,
          title = "Session Studio Analogique — Ambient Lo-Fi Mix",
          description =
            "Session complète enregistrée sur synthétiseur analogique avec éclairage ambre et violet doux. Parfait pour l'égaliseur audio et l'écoute en arrière-plan.",
          author = "Kael Sound Lab",
          publishedAt = "15 déc. 2026",
          thumbnailUrl = studioThumb,
          qualityLabel = "MP3 320 kbps",
          mimeType = "audio/mpeg",
          status = DownloadStatus.COMPLETED.name,
          priority = DownloadPriority.NORMAL.level,
          sortOrder = 3L,
          isFavorite = true,
          progressPercent = 100,
          downloadedBytes = 19_200_000L,
          totalBytes = 19_200_000L,
          localContentUri = null,
          localFileName = "session_studio_analogique.mp3",
          lastPlaybackPositionMs = 112_000L,
          lastDurationMs = 472_000L,
          createdAt = nowMs - (1 * day),
          updatedAt = nowMs - (5 * hour),
        ),
        DownloadRecordEntity(
          id = -1004L,
          originalUrl = "https://www.facebook.com/watch/?v=demo_creative_edit",
          platform = PlatformType.FACEBOOK.name,
          title = "Coulisses du montage vidéo et étalonnage crépusculaire",
          description =
            "Guide rapide sur le réglage des teintes bleu crépusculaire, orange ambré et violet clair pour un rendu cinématographique cohérent.",
          author = "Collectif Cadre",
          publishedAt = "14 déc. 2026",
          thumbnailUrl = bannerThumb,
          qualityLabel = "720p MP4",
          mimeType = "video/mp4",
          status = DownloadStatus.PAUSED.name,
          priority = DownloadPriority.NORMAL.level,
          sortOrder = 4L,
          progressPercent = 38,
          downloadedBytes = 31_200_000L,
          totalBytes = 82_000_000L,
          lastDurationMs = 540_000L,
          createdAt = nowMs - (2 * day),
          updatedAt = nowMs - (8 * hour),
        ),
        DownloadRecordEntity(
          id = -1005L,
          originalUrl = "https://x.com/demo_creator/status/1234567890",
          platform = PlatformType.X_TWITTER.name,
          title = "Vue aérienne d'une ville européenne au crépuscule",
          description =
            "Clip court extrait d'un fil photographie urbaine, prêt à être lancé dans la file de téléchargement.",
          author = "@urbanframes",
          publishedAt = "17 déc. 2026",
          thumbnailUrl = cityThumb,
          qualityLabel = "1080p MP4",
          mimeType = "video/mp4",
          status = DownloadStatus.ANALYZED.name,
          priority = DownloadPriority.NORMAL.level,
          sortOrder = 5L,
          progressPercent = 0,
          totalBytes = 16_500_000L,
          createdAt = nowMs - (3 * day),
          updatedAt = nowMs - (1 * day),
        ),
        DownloadRecordEntity(
          id = -1006L,
          originalUrl = "https://www.pinterest.com/pin/demo_autumn_palette/",
          platform = PlatformType.PINTEREST.name,
          title = "Fond d'écran montagne automnale — Édition Glassmorphism",
          description =
            "Photographie haute résolution aux tons ambre et lavande adaptée aux écrans AMOLED et tablettes.",
          author = "Palette Studio",
          publishedAt = "12 déc. 2026",
          thumbnailUrl = sunsetThumb,
          qualityLabel = "4K JPG",
          mimeType = "image/jpeg",
          status = DownloadStatus.COMPLETED.name,
          priority = DownloadPriority.LOW.level,
          sortOrder = 6L,
          isFavorite = true,
          progressPercent = 100,
          downloadedBytes = 5_100_000L,
          totalBytes = 5_100_000L,
          localFileName = "montagne_automnale_4k.jpg",
          createdAt = nowMs - (4 * day),
          updatedAt = nowMs - (2 * day),
        ),
        DownloadRecordEntity(
          id = -1007L,
          originalUrl = "https://www.threads.net/@demo_wave/post/offline_link",
          platform = PlatformType.THREADS.name,
          title = "Publication archivée hors connexion — Lien conservé",
          description =
            "Exemple illustrant la préservation automatique d'un lien et de sa description lorsqu'une erreur réseau interrompt l'accès.",
          author = "@demo_wave",
          publishedAt = "10 déc. 2026",
          thumbnailUrl = null,
          qualityLabel = "Lien Web",
          status = DownloadStatus.NETWORK_ERROR.name,
          priority = DownloadPriority.LOW.level,
          sortOrder = 7L,
          failureCategory = FailureCategory.NETWORK.name,
          failureMessage = "Connexion interrompue pendant la récupération du flux (exemple d'essai).",
          createdAt = nowMs - (6 * day),
          updatedAt = nowMs - (5 * day),
        ),
        DownloadRecordEntity(
          id = -1008L,
          originalUrl = "https://cdn.example.org/demo/synth_teaser.mp4",
          platform = PlatformType.DIRECT.name,
          title = "Teaser Synthétiseur — Flux direct en file d'attente",
          description =
            "Fichier MP4 direct en attente de téléchargement prioritaire.",
          author = "Serveur Démo",
          publishedAt = "19 déc. 2026",
          thumbnailUrl = studioThumb,
          qualityLabel = "1080p MP4",
          mimeType = "video/mp4",
          status = DownloadStatus.QUEUED.name,
          priority = DownloadPriority.HIGH.level,
          sortOrder = 8L,
          totalBytes = 64_000_000L,
          createdAt = nowMs - (1 * hour),
          updatedAt = nowMs - (12 * min),
        ),
      )

    val playlistRecordIds =
      mapOf(
        -2001L to setOf(-1001L, -1002L, -1006L),
        -2002L to setOf(-1003L, -1008L),
        -2003L to setOf(-1004L, -1005L, -1007L),
      )

    val playlists =
      listOf(
        PlaylistWithCount(
          id = -2001L,
          name = "Favoris Automne",
          description = "Sélection temporaire de visuels et vidéos crépusculaires",
          kind = CollectionKind.COLLECTION.name,
          categoryTag = "ambiance",
          colorHex = 0xFFFF9E43L,
          createdAt = nowMs - (5 * day),
          updatedAt = nowMs - (1 * hour),
          itemCount = playlistRecordIds[-2001L]?.size ?: 0,
        ),
        PlaylistWithCount(
          id = -2002L,
          name = "Sessions Audio",
          description = "Pistes et teasers sonores d'essai",
          kind = CollectionKind.PLAYLIST.name,
          categoryTag = "musique",
          colorHex = 0xFFB388FFL,
          createdAt = nowMs - (4 * day),
          updatedAt = nowMs - (3 * hour),
          itemCount = playlistRecordIds[-2002L]?.size ?: 0,
        ),
        PlaylistWithCount(
          id = -2003L,
          name = "À revoir",
          description = "Liens en attente, en pause ou conservés hors ligne",
          kind = CollectionKind.FOLDER.name,
          categoryTag = "file",
          colorHex = 0xFF4F8FF7L,
          createdAt = nowMs - (3 * day),
          updatedAt = nowMs - (6 * hour),
          itemCount = playlistRecordIds[-2003L]?.size ?: 0,
        ),
      )

    return TemporaryPreviewDataset(
      records = records,
      playlists = playlists,
      playlistRecordIds = playlistRecordIds,
    )
  }
}
