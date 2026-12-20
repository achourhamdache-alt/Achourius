package com.example.data.download

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.example.R
import com.example.data.extractor.HttpClientProvider
import com.example.data.local.DownloadRecordEntity
import com.example.data.local.DownloadRepository
import com.example.data.local.UserPreferencesRepository
import com.example.data.local.UserSettings
import com.example.model.DownloadPriority
import com.example.model.DownloadStatus
import com.example.model.ExtractedMedia
import com.example.model.FailureCategory
import com.example.model.MediaVariant
import com.example.model.PlatformType
import com.example.model.UsageEventType
import com.example.model.UserAgentMode
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.Request

class DownloadEngine(
  private val context: Context,
  private val repository: DownloadRepository,
  private val httpProvider: HttpClientProvider = HttpClientProvider(),
  private val availableBytesProvider: (() -> Long)? = null,
  private val preferencesRepository: UserPreferencesRepository? = null,
) {
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private val activeJobs = ConcurrentHashMap<Long, Job>()
  private val pendingHeaders = ConcurrentHashMap<Long, Map<String, String>>()
  private val pendingSafUris = ConcurrentHashMap<Long, Uri>()
  private val queueMutex = Mutex()
  @Volatile private var lastWifiOnly: Boolean = false
  @Volatile private var lastUserAgentMode: UserAgentMode = UserAgentMode.MOBILE
  private var networkCallback: ConnectivityManager.NetworkCallback? = null

  companion object {
    private const val CHANNEL_ID = "achourius_downloads"
    const val MAX_CONCURRENT_DOWNLOADS = 2
  }

  init {
    ensureNotificationChannel()
  }

  fun startDownload(
    media: ExtractedMedia,
    variant: MediaVariant,
    wifiOnly: Boolean,
    userAgentMode: UserAgentMode,
    existingRecordId: Long? = null,
    safDestinationUri: Uri? = null,
    priority: DownloadPriority = DownloadPriority.NORMAL,
  ) {
    lastWifiOnly = wifiOnly
    lastUserAgentMode = userAgentMode
    scope.launch {
      val now = System.currentTimeMillis()
      val safeFileName = buildSafeFileName(media.title, variant.extension)
      val recordId =
        if (existingRecordId != null && existingRecordId > 0L) {
          val existing = repository.getById(existingRecordId)
          if (existing != null) {
            repository.updateRecord(
              existing.copy(
                canonicalUrl = media.canonicalUrl,
                title = media.title,
                description = media.description ?: existing.description,
                author = media.author ?: existing.author,
                publishedAt = media.publishedAt ?: existing.publishedAt,
                thumbnailUrl = media.thumbnailUrl ?: existing.thumbnailUrl,
                mediaUrl = variant.url,
                qualityLabel = variant.label,
                mimeType = variant.mimeType,
                status = DownloadStatus.QUEUED.name,
                localFileName = safeFileName,
                localFileDeleted = false,
                failureCategory = null,
                failureMessage = null,
                updatedAt = now,
              )
            )
            existingRecordId
          } else {
            createNewRecord(media, variant, safeFileName, now, priority)
          }
        } else {
          createNewRecord(media, variant, safeFileName, now, priority)
        }

      if (variant.headers.isNotEmpty()) {
        pendingHeaders[recordId] = variant.headers
      }
      if (safDestinationUri != null) {
        pendingSafUris[recordId] = safDestinationUri
      }
      scheduleQueue()
    }
  }

  fun retryRecord(
    record: DownloadRecordEntity,
    wifiOnly: Boolean,
    userAgentMode: UserAgentMode,
  ) {
    lastWifiOnly = wifiOnly
    lastUserAgentMode = userAgentMode
    if (record.mediaUrl.isNullOrBlank()) return
    scope.launch {
      repository.markQueuedForDownload(record.id)
      scheduleQueue()
    }
  }

  fun enqueueRecords(
    recordIds: List<Long>,
    wifiOnly: Boolean,
    userAgentMode: UserAgentMode,
  ) {
    if (recordIds.isEmpty()) return
    lastWifiOnly = wifiOnly
    lastUserAgentMode = userAgentMode
    scope.launch {
      recordIds.forEach { id ->
        val record = repository.getById(id)
        if (record != null && !record.mediaUrl.isNullOrBlank()) {
          repository.markQueuedForDownload(id)
        }
      }
      scheduleQueue()
    }
  }

  fun pauseDownload(recordId: Long) {
    activeJobs.remove(recordId)?.cancel()
    scope.launch {
      val current = repository.getById(recordId) ?: return@launch
      if (current.status != DownloadStatus.COMPLETED.name) {
        repository.updateProgress(
          id = recordId,
          status = DownloadStatus.PAUSED,
          progress = current.progressPercent,
          downloadedBytes = current.downloadedBytes,
          totalBytes = current.totalBytes,
        )
      }
      scheduleQueue()
    }
  }

  fun pauseDownloads(recordIds: List<Long>) {
    if (recordIds.isEmpty()) return
    recordIds.forEach { id -> activeJobs.remove(id)?.cancel() }
    scope.launch {
      recordIds.forEach { id ->
        val current = repository.getById(id)
        if (current != null &&
          (current.status == DownloadStatus.DOWNLOADING.name ||
            current.status == DownloadStatus.QUEUED.name ||
            current.status == DownloadStatus.ANALYZING.name)
        ) {
          repository.updateProgress(
            id = id,
            status = DownloadStatus.PAUSED,
            progress = current.progressPercent,
            downloadedBytes = current.downloadedBytes,
            totalBytes = current.totalBytes,
          )
        }
      }
      scheduleQueue()
    }
  }

  fun notifyPriorityOrOrderChanged() {
    scope.launch { scheduleQueue() }
  }

  private suspend fun createNewRecord(
    media: ExtractedMedia,
    variant: MediaVariant,
    fileName: String,
    now: Long,
    priority: DownloadPriority,
  ): Long {
    return repository.insertOrCreateRecord(
      DownloadRecordEntity(
        originalUrl = media.originalUrl,
        canonicalUrl = media.canonicalUrl,
        platform = media.platform.name,
        title = media.title,
        description = media.description,
        author = media.author,
        publishedAt = media.publishedAt,
        thumbnailUrl = media.thumbnailUrl,
        mediaUrl = variant.url,
        qualityLabel = variant.label,
        mimeType = variant.mimeType,
        status = DownloadStatus.QUEUED.name,
        priority = priority.level,
        localFileName = fileName,
        totalBytes = variant.estimatedBytes,
        createdAt = now,
        updatedAt = now,
      )
    )
  }

  private suspend fun scheduleQueue() {
    queueMutex.withLock {
      if (activeJobs.size >= MAX_CONCURRENT_DOWNLOADS) return
      val queued = repository.getQueuedRecordsByPriorityAndOrder()
      for (record in queued) {
        if (activeJobs.size >= MAX_CONCURRENT_DOWNLOADS) break
        if (activeJobs.containsKey(record.id)) continue
        val mediaUrl = record.mediaUrl
        if (mediaUrl.isNullOrBlank()) continue
        val fileName =
          record.localFileName?.takeIf { it.isNotBlank() }
            ?: buildSafeFileName(record.title, mediaUrl.substringAfterLast('.', "mp4").take(4))
        launchJob(
          recordId = record.id,
          originalUrl = record.originalUrl,
          platform = PlatformType.fromName(record.platform),
          mediaUrl = mediaUrl,
          title = record.title,
          mimeType = record.mimeType ?: "video/mp4",
          fileName = fileName,
          wifiOnly = lastWifiOnly,
          userAgentMode = lastUserAgentMode,
          headers = pendingHeaders.remove(record.id).orEmpty(),
          safDestinationUri = pendingSafUris.remove(record.id),
        )
      }
    }
  }

  private fun launchJob(
    recordId: Long,
    originalUrl: String,
    platform: PlatformType,
    mediaUrl: String,
    title: String,
    mimeType: String,
    fileName: String,
    wifiOnly: Boolean,
    userAgentMode: UserAgentMode,
    headers: Map<String, String>,
    safDestinationUri: Uri?,
  ) {
    activeJobs.remove(recordId)?.cancel()
    val job =
      scope.launch {
        try {
          if (wifiOnly && !isOnWifi()) {
            repository.savePreservedOutcome(
              existingId = recordId,
              originalUrl = originalUrl,
              canonicalUrl = mediaUrl,
              platform = platform,
              title = title,
              status = DownloadStatus.PAUSED,
              category = FailureCategory.NETWORK,
              message = "En attente du Wi-Fi (option Wi-Fi uniquement activée).",
            )
            return@launch
          }

          repository.updateProgress(recordId, DownloadStatus.DOWNLOADING, 0, 0L, -1L)

          val reqBuilder =
            Request.Builder()
              .url(mediaUrl)
              .header("User-Agent", httpProvider.userAgentFor(userAgentMode))
          httpProvider.getAuthorizedCookies(mediaUrl)?.let { reqBuilder.header("Cookie", it) }
          headers.forEach { (k, v) -> reqBuilder.header(k, v) }

          httpProvider.client.newCall(reqBuilder.build()).execute().use { response ->
            if (!response.isSuccessful) {
              val status =
                if (response.code == 401 || response.code == 403) DownloadStatus.AUTH_REQUIRED
                else DownloadStatus.FAILED
              val cat =
                if (response.code == 401 || response.code == 403) FailureCategory.ACCESS_RESTRICTED
                else FailureCategory.TECHNICAL
              repository.savePreservedOutcome(
                existingId = recordId,
                originalUrl = originalUrl,
                canonicalUrl = response.request.url.toString(),
                platform = platform,
                title = title,
                status = status,
                category = cat,
                message = "Erreur HTTP ${response.code} lors du téléchargement.",
              )
              return@launch
            }

            val body = response.body ?: throw IOException("Corps de réponse vide.")
            val totalBytes = body.contentLength()
            val resolvedMime = response.header("Content-Type")?.substringBefore(';') ?: mimeType

            val settings = preferencesRepository?.getCurrentSettingsSnapshot() ?: UserSettings()
            val reserveFloorBytes = settings.minFreeStorageMb.toLong().coerceAtLeast(100L) * 1024L * 1024L
            val availBytes = queryAvailableStorageBytes()
            val contentPlusBuffer = if (totalBytes > 0L) totalBytes + (512L * 1024L) else 512L * 1024L
            val minNeeded = maxOf(contentPlusBuffer, reserveFloorBytes)
            if (availBytes in 0L until minNeeded) {
              repository.savePreservedOutcome(
                existingId = recordId,
                originalUrl = originalUrl,
                canonicalUrl = mediaUrl,
                platform = platform,
                title = title,
                status = DownloadStatus.FAILED,
                category = FailureCategory.TECHNICAL,
                message =
                  "Espace de stockage insuffisant (${availBytes / (1024L * 1024L)} Mo libres, réserve ${settings.minFreeStorageMb} Mo) — lien et données préservés.",
              )
              return@launch
            }

            if (settings.dataSaverEnabled) {
              val usedThisMonth = repository.getCurrentMonthTransferredBytes()
              val limitBytes = settings.monthlyDataLimitMb.toLong().coerceAtLeast(100L) * 1024L * 1024L
              val projected = usedThisMonth + totalBytes.coerceAtLeast(0L)
              if (usedThisMonth >= limitBytes || (totalBytes > 0L && projected > limitBytes)) {
                repository.savePreservedOutcome(
                  existingId = recordId,
                  originalUrl = originalUrl,
                  canonicalUrl = mediaUrl,
                  platform = platform,
                  title = title,
                  status = DownloadStatus.PAUSED,
                  category = FailureCategory.NETWORK,
                  message =
                    "Limite de consommation atteinte (${usedThisMonth / (1024L * 1024L)} / ${settings.monthlyDataLimitMb} Mo) — mis en pause.",
                )
                return@launch
              }
            }

            val target =
              if (safDestinationUri != null) {
                prepareSafOutput(safDestinationUri)
              } else {
                prepareMediaStoreOutput(fileName, resolvedMime)
              }

            var downloaded = 0L
            var lastDbUpdate = 0L

            try {
              target.outputStream.use { out ->
                body.byteStream().use { input ->
                  val buffer = ByteArray(16 * 1024)
                  while (true) {
                    coroutineContext.ensureActive()
                    val read = input.read(buffer)
                    if (read == -1) break
                    out.write(buffer, 0, read)
                    downloaded += read
                    val now = System.currentTimeMillis()
                    if (now - lastDbUpdate > 450L) {
                      val pct =
                        if (totalBytes > 0L) ((downloaded * 100) / totalBytes).toInt().coerceIn(0, 99)
                        else 0
                      repository.updateProgress(
                        recordId,
                        DownloadStatus.DOWNLOADING,
                        pct,
                        downloaded,
                        totalBytes,
                      )
                      lastDbUpdate = now
                    }
                  }
                  out.flush()
                }
              }
              target.finalizeSuccess()
              val finalSize = if (totalBytes > 0L) totalBytes else downloaded
              repository.markCompleted(
                id = recordId,
                totalBytes = finalSize,
                contentUri = target.resultUri.toString(),
                fileName = fileName,
              )
              runCatching {
                repository.logUsageEvent(
                  type = UsageEventType.DOWNLOAD_COMPLETED,
                  platform = platform,
                  title = title,
                  bytesTransferred = finalSize,
                  wasWifi = isOnWifi(),
                )
              }
              runCatching { notifyCompleted(recordId.toInt(), title) }
            } catch (t: Throwable) {
              target.abortOnFailure()
              throw t
            }
          }
        } catch (ce: CancellationException) {
          throw ce
        } catch (io: IOException) {
          if (isOutOfSpaceError(io)) {
            repository.savePreservedOutcome(
              existingId = recordId,
              originalUrl = originalUrl,
              canonicalUrl = mediaUrl,
              platform = platform,
              title = title,
              status = DownloadStatus.FAILED,
              category = FailureCategory.TECHNICAL,
              message =
                "Espace de stockage insuffisant pendant l'écriture : téléchargement annulé sans perte de vos données.",
            )
          } else {
            repository.savePreservedOutcome(
              existingId = recordId,
              originalUrl = originalUrl,
              canonicalUrl = mediaUrl,
              platform = platform,
              title = title,
              status = DownloadStatus.NETWORK_ERROR,
              category = FailureCategory.NETWORK,
              message = "Téléchargement interrompu (réseau) : ${io.localizedMessage ?: "erreur I/O"}",
            )
          }
        } catch (t: Throwable) {
          repository.savePreservedOutcome(
            existingId = recordId,
            originalUrl = originalUrl,
            canonicalUrl = mediaUrl,
            platform = platform,
            title = title,
            status = DownloadStatus.FAILED,
            category = FailureCategory.TECHNICAL,
            message = t.localizedMessage ?: "Erreur technique inattendue.",
          )
        } finally {
          activeJobs.remove(recordId)
          scope.launch { scheduleQueue() }
        }
      }
    activeJobs[recordId] = job
  }

  private data class OutputTarget(
    val outputStream: OutputStream,
    val resultUri: Uri,
    val finalizeSuccess: () -> Unit,
    val abortOnFailure: () -> Unit,
  )

  private fun prepareSafOutput(uri: Uri): OutputTarget {
    val stream =
      context.contentResolver.openOutputStream(uri)
        ?: throw IOException("Impossible d'écrire vers le fichier choisi.")
    return OutputTarget(
      outputStream = stream,
      resultUri = uri,
      finalizeSuccess = {},
      abortOnFailure = {},
    )
  }

  private fun prepareMediaStoreOutput(fileName: String, mimeType: String): OutputTarget {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      val resolver = context.contentResolver
      val (collection, relativePath) =
        when {
          mimeType.startsWith("video/") ->
            MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to
              "${Environment.DIRECTORY_MOVIES}/AchouriusDownloader"
          mimeType.startsWith("audio/") ->
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to
              "${Environment.DIRECTORY_MUSIC}/AchouriusDownloader"
          mimeType.startsWith("image/") ->
            MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to
              "${Environment.DIRECTORY_PICTURES}/AchouriusDownloader"
          else ->
            MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to
              "${Environment.DIRECTORY_DOWNLOADS}/AchouriusDownloader"
        }

      val values =
        ContentValues().apply {
          put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
          put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
          put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
          put(MediaStore.MediaColumns.IS_PENDING, 1)
        }

      val uri =
        resolver.insert(collection, values)
          ?: throw IOException("Impossible de créer le fichier dans MediaStore.")
      val stream =
        resolver.openOutputStream(uri)
          ?: throw IOException("Impossible d'ouvrir le flux d'écriture MediaStore.")

      return OutputTarget(
        outputStream = stream,
        resultUri = uri,
        finalizeSuccess = {
          val doneValues = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
          resolver.update(uri, doneValues, null, null)
        },
        abortOnFailure = { runCatching { resolver.delete(uri, null, null) } },
      )
    } else {
      val baseDir =
        context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
      val dir = File(baseDir, "AchouriusDownloader").apply { mkdirs() }
      val targetFile = File(dir, fileName)
      val contentUri =
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", targetFile)
      return OutputTarget(
        outputStream = targetFile.outputStream(),
        resultUri = contentUri,
        finalizeSuccess = {},
        abortOnFailure = { runCatching { targetFile.delete() } },
      )
    }
  }

  private fun queryAvailableStorageBytes(): Long {
    availableBytesProvider?.let { return it() }
    return runCatching {
      val stat = StatFs(context.filesDir.absolutePath)
      if (stat.totalBytes <= 0L) -1L else stat.availableBytes
    }.getOrDefault(-1L)
  }

  private fun isOutOfSpaceError(io: IOException): Boolean {
    val msg = io.message?.lowercase().orEmpty()
    return msg.contains("no space left") ||
      msg.contains("enospc") ||
      msg.contains("disk full") ||
      msg.contains("espace insuffisant")
  }

  private fun isOnWifi(): Boolean {
    val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
    val network = cm.activeNetwork ?: return false
    val caps = cm.getNetworkCapabilities(network) ?: return false
    return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
      caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
  }

  private fun buildSafeFileName(title: String, extension: String): String {
    val sanitized =
      title
        .replace(Regex("""[^a-zA-Z0-9À-ÿ _-]"""), "_")
        .replace(Regex("""\s+"""), " ")
        .trim()
        .take(50)
        .ifBlank { "achourius_media" }
    val cleanExt = extension.lowercase().replace(Regex("""[^a-z0-9]"""), "").ifBlank { "mp4" }
    val suffix = (System.currentTimeMillis() % 10000).toString()
    return "${sanitized}_$suffix.$cleanExt"
  }

  private fun ensureNotificationChannel() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
      val channel =
        NotificationChannel(
          CHANNEL_ID,
          "Téléchargements Achourius",
          NotificationManager.IMPORTANCE_LOW,
        )
      manager?.createNotificationChannel(channel)
    }
  }

  private fun notifyCompleted(notificationId: Int, title: String) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      val granted =
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
          PackageManager.PERMISSION_GRANTED
      if (!granted) return
    }
    val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
    val notification =
      NotificationCompat.Builder(context, CHANNEL_ID)
        .setSmallIcon(R.mipmap.ic_launcher)
        .setContentTitle("Téléchargement terminé")
        .setContentText(title)
        .setAutoCancel(true)
        .build()
    manager.notify(notificationId, notification)
  }

  fun startConnectivityMonitor(onRestored: () -> Unit) {
    val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
    stopConnectivityMonitor()
    val cb =
      object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
          onRestored()
        }
      }
    networkCallback = cb
    runCatching {
      val request =
        NetworkRequest.Builder()
          .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
          .build()
      cm.registerNetworkCallback(request, cb)
    }
  }

  fun stopConnectivityMonitor() {
    val cb = networkCallback ?: return
    val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    runCatching { cm?.unregisterNetworkCallback(cb) }
    networkCallback = null
  }

  fun getRuntimeStatus(wifiOnlySetting: Boolean): DownloadEngineRuntimeStatus {
    val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    val caps = cm?.activeNetwork?.let { cm.getNetworkCapabilities(it) }
    val networkAvailable =
      caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) ?: (cm == null)
    val onWifi = isOnWifi()
    return DownloadEngineRuntimeStatus(
      activeJobCount = activeJobs.size,
      maxConcurrentDownloads = MAX_CONCURRENT_DOWNLOADS,
      wifiOnlyMode = wifiOnlySetting,
      isNetworkAvailable = networkAvailable,
      isOnWifi = onWifi,
    )
  }
}

data class DownloadEngineRuntimeStatus(
  val activeJobCount: Int,
  val maxConcurrentDownloads: Int,
  val wifiOnlyMode: Boolean,
  val isNetworkAvailable: Boolean,
  val isOnWifi: Boolean,
)
