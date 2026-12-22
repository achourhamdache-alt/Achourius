package com.example

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AchouriusDatabase
import com.example.data.local.ApkArchiveInspector
import com.example.data.local.CandidateApkMetadata
import com.example.data.local.DataVaultManager
import com.example.data.local.DownloadRecordEntity
import com.example.data.local.DownloadRepository
import com.example.data.local.InstalledAppIdentity
import com.example.data.local.UserPreferencesRepository
import com.example.data.update.AndroidApkInstaller
import com.example.data.update.ApkInstallAction
import com.example.data.update.GitHubActionsUpdateClient
import com.example.data.update.ProjectZipCompatibilityInspector
import com.example.data.update.RemoteBuildConfig
import com.example.data.update.RemoteBuildType
import com.example.data.update.RemoteBuildWorkflowTemplate
import com.example.data.update.RemoteUpdateConfigStore
import com.example.data.update.RemoteUpdateOrchestrator
import com.example.data.update.RemoteUpdateSessionState
import com.example.data.update.RemoteUpdateStage
import com.example.data.update.TokenCipher
import com.example.ui.components.RemoteUpdateCard
import com.example.ui.theme.AchouriusTheme
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONArray
import org.json.JSONObject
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
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RemotePhoneUpdateTest {

  @get:Rule val composeRule = createComposeRule()

  private lateinit var context: Context
  private lateinit var database: AchouriusDatabase
  private lateinit var vaultManager: DataVaultManager
  private lateinit var repository: DownloadRepository

  private val trustedCertSha =
    "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
  private val rogueCertSha =
    "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"

  private val testTokenCipher =
    object : TokenCipher {
      override fun encrypt(plainText: String): Pair<String, String> =
        "test-iv" to plainText.reversed()

      override fun decrypt(ivB64: String, cipherB64: String): String? =
        if (ivB64 == "test-iv") cipherB64.reversed() else null
    }

  @Before
  fun setUp() {
    runCatching {
      val field = androidx.core.content.FileProvider::class.java.getDeclaredField("sCache")
      field.isAccessible = true
      (field.get(null) as? MutableMap<*, *>)?.clear()
    }
    context = ApplicationProvider.getApplicationContext()
    database =
      Room.inMemoryDatabaseBuilder(context, AchouriusDatabase::class.java)
        .allowMainThreadQueries()
        .build()
    vaultManager = DataVaultManager(context)
    repository =
      DownloadRepository(
        dao = database.downloadRecordDao(),
        playlistDao = database.playlistDao(),
        database = database,
        vaultManager = vaultManager,
        preferencesRepository = UserPreferencesRepository(context),
      )
  }

  @After
  fun tearDown() {
    database.close()
    context.getSharedPreferences(RemoteUpdateConfigStore.PREFS_NAME, Context.MODE_PRIVATE)
      .edit()
      .clear()
      .commit()
  }

  private fun baseInstalledIdentity(): InstalledAppIdentity =
    InstalledAppIdentity(
      packageName = "com.aistudio.achourius.dlkwmz",
      versionCode = 1L,
      versionName = "1.0.0",
      androidSdkInt = 35,
      signingCertSha256List = listOf(trustedCertSha),
      pinnedKeySha256 = trustedCertSha,
    )

  private fun writeSampleProjectZip(
    targetFile: File,
    wrapInSubfolder: Boolean = true,
    applicationId: String = "com.aistudio.achourius.dlkwmz",
    versionCode: Int = 2,
    versionName: String = "1.1.0",
    minSdk: Int = 24,
    schemaVersion: Int = AchouriusDatabase.CURRENT_SCHEMA_VERSION,
    includeDestructiveMigration: Boolean = false,
    includeReleaseSigning: Boolean = true,
    includeDexPretendingApk: Boolean = false,
  ) {
    val prefix = if (wrapInSubfolder) "achourius-export/" else ""
    val signingBlock =
      if (includeReleaseSigning) {
        """
        signingConfigs {
          create("release") {
            storeFile = file("my-upload-key.jks")
          }
        }
        """.trimIndent()
      } else {
        ""
      }

    val gradleContent =
      """
      android {
        namespace = "com.example"
        defaultConfig {
          applicationId = "$applicationId"
          minSdk = $minSdk
          targetSdk = 36
          versionCode = $versionCode
          versionName = "$versionName"
        }
        $signingBlock
      }
      """.trimIndent()

    val dbContent =
      """
      package com.example.data.local
      @Database(version = $schemaVersion)
      abstract class AchouriusDatabase {
        companion object {
          const val CURRENT_SCHEMA_VERSION = $schemaVersion
        }
        ${if (includeDestructiveMigration) "fun bad() { fallbackToDestructiveMigration() }" else ""}
      }
      """.trimIndent()

    ZipOutputStream(targetFile.outputStream()).use { zos ->
      fun putEntry(name: String, content: String) {
        zos.putNextEntry(ZipEntry("$prefix$name"))
        zos.write(content.toByteArray(Charsets.UTF_8))
        zos.closeEntry()
      }
      putEntry("settings.gradle.kts", """rootProject.name = "Achourius Downloader"""")
      putEntry("app/build.gradle.kts", gradleContent)
      putEntry(
        "app/src/main/AndroidManifest.xml",
        """<manifest package="com.example"><application/></manifest>""",
      )
      putEntry("app/src/main/java/com/example/data/local/AchouriusDatabase.kt", dbContent)
      putEntry("gradlew", "#!/bin/sh\necho gradle\n")
      // Sensitive/generated files that must be excluded before push
      putEntry("local.properties", "sdk.dir=/secret/path")
      putEntry("app/build/outputs/old.apk", "ignored")
      putEntry("secret.jks", "never-upload")
      if (includeDexPretendingApk) {
        zos.putNextEntry(ZipEntry("classes.dex"))
        zos.write(byteArrayOf(0x64, 0x65, 0x78))
        zos.closeEntry()
      }
    }
  }

  private fun buildZipArtifactBytes(apkBytes: ByteArray, shaOverride: String? = null): ByteArray {
    val baos = ByteArrayOutputStream()
    val digest = shaOverride ?: sha256Hex(apkBytes)
    ZipOutputStream(baos).use { zos ->
      zos.putNextEntry(ZipEntry("achourius-update.apk"))
      zos.write(apkBytes)
      zos.closeEntry()

      zos.putNextEntry(ZipEntry("apk-sha256.txt"))
      zos.write("$digest  dist-apk/achourius-update.apk\n".toByteArray(Charsets.UTF_8))
      zos.closeEntry()
    }
    return baos.toByteArray()
  }

  private fun sha256Hex(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

  @Test
  fun `project zip compatibility inspector accepts valid AI Studio ZIP strips root filters secrets and rejects invalid archives`() {
    val inspector = ProjectZipCompatibilityInspector(context)
    val installed = baseInstalledIdentity()

    val validZip = File(context.cacheDir, "ai_studio_valid.zip")
    val apkMasqueradeZip = File(context.cacheDir, "wrong_apk.zip")
    val downgradeZip = File(context.cacheDir, "downgrade.zip")

    try {
      writeSampleProjectZip(validZip, wrapInSubfolder = true, versionCode = 2, versionName = "1.1.0")
      val validParsed =
        inspector.inspectSourceZip(Uri.fromFile(validZip), "ai_studio_valid.zip", installed).getOrThrow()

      assertTrue(validParsed.report.isCompatibleForRemoteBuild)
      assertEquals("com.aistudio.achourius.dlkwmz", validParsed.report.detectedApplicationId)
      assertEquals(2L, validParsed.report.detectedVersionCode)
      assertEquals("1.1.0", validParsed.report.detectedVersionName)
      assertTrue(validParsed.entries.any { it.relativePath == "app/build.gradle.kts" })
      assertFalse(validParsed.entries.any { it.relativePath.contains("local.properties") })
      assertFalse(validParsed.entries.any { it.relativePath.contains("secret.jks") })
      assertFalse(validParsed.entries.any { it.relativePath.startsWith("app/build/") })
      assertTrue(validParsed.report.sourceNotApkNotice.contains("GitHub Actions"))

      // APK pretending to be ZIP is blocked
      writeSampleProjectZip(apkMasqueradeZip, includeDexPretendingApk = true)
      val apkRejected =
        inspector.inspectSourceZip(Uri.fromFile(apkMasqueradeZip), "wrong_apk.zip", installed).getOrThrow()
      assertFalse(apkRejected.report.isCompatibleForRemoteBuild)

      // Downgrade + wrong package + destructive migration are all caught
      writeSampleProjectZip(
        downgradeZip,
        applicationId = "com.other.rogue",
        versionCode = 0,
        schemaVersion = AchouriusDatabase.CURRENT_SCHEMA_VERSION - 1,
        includeDestructiveMigration = true,
      )
      val downgraded =
        inspector.inspectSourceZip(Uri.fromFile(downgradeZip), "downgrade.zip", installed).getOrThrow()
      assertFalse(downgraded.report.isCompatibleForRemoteBuild)
      assertTrue(downgraded.report.blockingReasons.size >= 3)
      // Equal versionCode must be rejected (strictly increasing required)
      val equalVersionZip = File(context.cacheDir, "equal_version.zip")
      try {
        writeSampleProjectZip(equalVersionZip, versionCode = 1, versionName = "1.0.0")
        val equalReport =
          inspector.inspectSourceZip(Uri.fromFile(equalVersionZip), "equal_version.zip", installed).getOrThrow()
        assertFalse(equalReport.report.isCompatibleForRemoteBuild)
      } finally {
        equalVersionZip.delete()
      }
    } finally {
      validZip.delete()
      apkMasqueradeZip.delete()
      downgradeZip.delete()
    }
  }

  @Test
  fun `remote update config store saves config and token safely via cipher and fails closed without keystore`() {
    val store = RemoteUpdateConfigStore(context, tokenCipher = testTokenCipher)
    val config =
      RemoteBuildConfig(
        owner = "achourius",
        repo = "achourius-downloader",
        branch = "achourius-auto-build",
        buildType = RemoteBuildType.RELEASE,
      )
    store.saveConfig(config)
    assertTrue(store.saveToken("github_pat_secret_12345678"))

    val loaded = store.loadConfig()
    assertEquals("achourius", loaded.owner)
    assertEquals("achourius-downloader", loaded.repo)
    assertTrue(store.hasToken())
    assertEquals("github_pat_secret_12345678", store.loadToken())
    assertTrue(store.maskedTokenHint().contains("••••"))

    store.clearToken()
    assertFalse(store.hasToken())
    assertNull(store.loadToken())

    // Fail-closed: when cipher returns null (simulating unavailable AndroidKeyStore), NO plaintext or Base64 fallback is persisted
    val failingCipher =
      object : TokenCipher {
        override fun encrypt(plainText: String): Pair<String, String>? = null

        override fun decrypt(ivB64: String, cipherB64: String): String? = null
      }
    val strictStore = RemoteUpdateConfigStore(context, tokenCipher = failingCipher)
    val rawToken = "github_pat_must_never_be_plaintext"
    assertFalse(strictStore.saveToken(rawToken))
    assertFalse(strictStore.hasToken())
    assertNull(strictStore.loadToken())

    val prefs =
      context.getSharedPreferences(RemoteUpdateConfigStore.PREFS_NAME, Context.MODE_PRIVATE)
    assertFalse(prefs.contains("github_pat_local_v1"))
    assertTrue(prefs.all.values.none { it.toString().contains(rawToken) })
  }

  @Test
  fun `end to end phone remote build pushes incremental zip triggers workflow verifies apk and preserves all database records`() =
    runTest {
      // Seed user data & playlist that must remain intact across update lifecycle
      database.downloadRecordDao().insertRecord(
        DownloadRecordEntity(
          originalUrl = "https://example.org/important-video",
          platform = "GENERIC",
          title = "Vidéo importante conservée",
          status = "COMPLETED",
        )
      )
      repository.createPlaylist("Mes favoris préservés")

      val projectZip = File(context.cacheDir, "aistudio_update_v2.zip")
      val candidateApkBytes = "FAKE_SIGNED_VALID_APK_BINARY_V2".toByteArray(Charsets.UTF_8)
      val artifactZipBytes = buildZipArtifactBytes(candidateApkBytes)

      val createdIsoNow =
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
          timeZone = TimeZone.getTimeZone("UTC")
        }.format(Date(System.currentTimeMillis() + 5_000L))

      var uploadedBlobCount = 0
      var dispatchedBuildType: String? = null
      var pollCount = 0

      // Pre-populate gradlew blob SHA so incremental push reuses it instead of re-uploading!
      val existingGradlewSha =
        ProjectZipCompatibilityInspector(context).computeGitBlobSha1("#!/bin/sh\necho gradle\n".toByteArray(Charsets.UTF_8))

      val interceptor = Interceptor { chain ->
        val req = chain.request()
        val path = req.url.encodedPath
        val body: ByteArray
        val code: Int
        val contentType: String

        when {
          req.method == "GET" && path.endsWith("/git/ref/heads/achourius-auto-build") -> {
            code = 200
            contentType = "application/json"
            body = JSONObject().put("object", JSONObject().put("sha", "commit_head_1")).toString().toByteArray()
          }
          req.method == "GET" && path.endsWith("/git/commits/commit_head_1") -> {
            code = 200
            contentType = "application/json"
            body = JSONObject().put("tree", JSONObject().put("sha", "tree_base_1")).toString().toByteArray()
          }
          req.method == "GET" && path.endsWith("/git/trees/tree_base_1") -> {
            code = 200
            contentType = "application/json"
            body =
              JSONObject()
                .put(
                  "tree",
                  JSONArray().put(
                    JSONObject()
                      .put("path", "gradlew")
                      .put("type", "blob")
                      .put("sha", existingGradlewSha)
                  ),
                )
                .toString()
                .toByteArray()
          }
          req.method == "POST" && path.endsWith("/git/blobs") -> {
            uploadedBlobCount++
            code = 201
            contentType = "application/json"
            body = JSONObject().put("sha", "blob_sha_$uploadedBlobCount").toString().toByteArray()
          }
          req.method == "POST" && path.endsWith("/git/trees") -> {
            code = 201
            contentType = "application/json"
            body = JSONObject().put("sha", "new_tree_sha").toString().toByteArray()
          }
          req.method == "POST" && path.endsWith("/git/commits") -> {
            code = 201
            contentType = "application/json"
            body = JSONObject().put("sha", "new_commit_sha").toString().toByteArray()
          }
          req.method == "PATCH" && path.endsWith("/git/refs/heads/achourius-auto-build") -> {
            code = 200
            contentType = "application/json"
            body = JSONObject().put("object", JSONObject().put("sha", "new_commit_sha")).toString().toByteArray()
          }
          req.method == "POST" && path.endsWith("/dispatches") -> {
            dispatchedBuildType = "release"
            code = 204
            contentType = "application/json"
            body = ByteArray(0)
          }
          req.method == "GET" && path.endsWith("/runs") -> {
            pollCount++
            val runStatus = if (pollCount == 1) "in_progress" else "completed"
            val runConclusion = if (pollCount == 1) JSONObject.NULL else "success"
            code = 200
            contentType = "application/json"
            body =
              JSONObject()
                .put(
                  "workflow_runs",
                  JSONArray().put(
                    JSONObject()
                      .put("id", 9001L)
                      .put("run_number", 42)
                      .put("status", runStatus)
                      .put("conclusion", runConclusion)
                      .put("html_url", "https://github.com/achourius/repo/actions/runs/9001")
                      .put("created_at", createdIsoNow)
                  ),
                )
                .toString()
                .toByteArray()
          }
          req.method == "GET" && path.endsWith("/actions/runs/9001/artifacts") -> {
            code = 200
            contentType = "application/json"
            body =
              JSONObject()
                .put(
                  "artifacts",
                  JSONArray().put(
                    JSONObject()
                      .put("id", 777L)
                      .put("name", RemoteBuildWorkflowTemplate.ARTIFACT_NAME)
                      .put("expired", false)
                      .put("archive_download_url", "https://api.github.test/artifacts/777/zip")
                  ),
                )
                .toString()
                .toByteArray()
          }
          req.method == "GET" && path.endsWith("/artifacts/777/zip") -> {
            code = 200
            contentType = "application/zip"
            body = artifactZipBytes
          }
          else -> {
            code = 404
            contentType = "application/json"
            body = """{"message":"unhandled: ${req.method} $path"}""".toByteArray()
          }
        }

        Response.Builder()
          .request(req)
          .protocol(Protocol.HTTP_1_1)
          .code(code)
          .message("OK")
          .body(body.toResponseBody(contentType.toMediaType()))
          .build()
      }

      val fakeApkInspector =
        object : ApkArchiveInspector {
          override fun readInstalledIdentity(): Result<InstalledAppIdentity> =
            Result.success(baseInstalledIdentity())

          override fun inspectCandidateApk(
            sourceUri: Uri,
            displayFileName: String,
          ): Result<CandidateApkMetadata> {
            val fileBytes =
              context.contentResolver.openInputStream(sourceUri)!!.use { it.readBytes() }
            return Result.success(
              CandidateApkMetadata(
                fileName = displayFileName,
                fileSizeBytes = fileBytes.size.toLong(),
                fileSha256 = sha256Hex(fileBytes),
                packageName = "com.aistudio.achourius.dlkwmz",
                versionCode = 2L,
                versionName = "1.1.0",
                minSdkVersion = 24,
                targetSdkVersion = 36,
                signingCertSha256List = listOf(trustedCertSha),
              )
            )
          }
        }

      try {
        writeSampleProjectZip(projectZip, versionCode = 2, versionName = "1.1.0")
        val client =
          GitHubActionsUpdateClient(
            httpClient = OkHttpClient.Builder().addInterceptor(interceptor).build(),
            apiBaseUrl = "https://api.github.test",
            pollIntervalMs = 10L,
            maxBuildWaitMs = 5_000L,
          )
        val orchestrator =
          RemoteUpdateOrchestrator(
            context = context,
            repository = repository,
            apkInspector = fakeApkInspector,
            gitHubClient = client,
            configStore = RemoteUpdateConfigStore(context, tokenCipher = testTokenCipher),
          )
        val config =
          RemoteBuildConfig(
            owner = "achourius",
            repo = "repo",
            branch = "achourius-auto-build",
            buildType = RemoteBuildType.RELEASE,
          )
        assertTrue(orchestrator.saveConfig(config, "github_pat_valid_token"))

        val inspectState = orchestrator.inspectSelectedZip(Uri.fromFile(projectZip), "aistudio_update_v2.zip")
        assertEquals(RemoteUpdateStage.ZIP_READY, inspectState.stage)

        val observedStages = mutableListOf<RemoteUpdateStage>()
        val finalState =
          orchestrator.executeRemoteBuildAndVerify(config) { progress ->
            observedStages.add(progress.stage)
          }

        assertEquals(RemoteUpdateStage.READY_TO_INSTALL, finalState.stage)
        assertTrue(finalState.preUpdateSnapshotCreated)
        assertEquals("release", dispatchedBuildType)
        assertEquals(5, uploadedBlobCount) // gradlew reused (6 entries total minus 1 reused!)
        assertEquals(1, finalState.pushSummary?.reusedBlobCount)
        assertNotNull(finalState.verifiedApkPath)
        val verifiedApkFile = File(finalState.verifiedApkPath!!)
        assertTrue(verifiedApkFile.exists())
        assertTrue(finalState.verificationReport?.allowed == true)
        assertTrue(observedStages.contains(RemoteUpdateStage.CREATING_BACKUP))
        assertTrue(observedStages.contains(RemoteUpdateStage.COMPILING_REMOTE))
        assertTrue(observedStages.contains(RemoteUpdateStage.VERIFYING_APK))

        val expectedSha = sha256Hex(candidateApkBytes)
        // Verify installer prepares FileProvider intent for the verified APK and rejects ZIPs
        val installAction =
          AndroidApkInstaller.prepareInstallAction(
            context = context,
            apkFile = verifiedApkFile,
            apkInspector = fakeApkInspector,
            expectedFileSha256 = expectedSha,
            expectedCertSha256 = trustedCertSha,
            bypassPermissionCheckForTest = true,
          ).getOrThrow()
        assertTrue(installAction is ApkInstallAction.ReadyToLaunchInstaller)
        val launchIntent = (installAction as ApkInstallAction.ReadyToLaunchInstaller).installIntent
        assertEquals(Intent.ACTION_VIEW, launchIntent.action)
        assertEquals("application/vnd.android.package-archive", launchIntent.type)
        assertTrue((launchIntent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0)

        val zipInstallRefused =
          AndroidApkInstaller.prepareInstallAction(
            context = context,
            apkFile = projectZip,
            apkInspector = fakeApkInspector,
            expectedFileSha256 = expectedSha,
            bypassPermissionCheckForTest = true,
          )
        assertTrue(zipInstallRefused.isFailure)

        // Tampering the staged APK between verification and ACTION_VIEW MUST fail closed and delete it
        verifiedApkFile.writeText("TAMPERED_AFTER_VERIFICATION")
        val tamperedInstall =
          AndroidApkInstaller.prepareInstallAction(
            context = context,
            apkFile = verifiedApkFile,
            apkInspector = fakeApkInspector,
            expectedFileSha256 = expectedSha,
            expectedCertSha256 = trustedCertSha,
            bypassPermissionCheckForTest = true,
          )
        assertTrue(tamperedInstall.isFailure)
        assertFalse(verifiedApkFile.exists())

        // All existing records, playlists & vault snapshots survived completely intact
        assertEquals(1, database.downloadRecordDao().observeAllRecords().first().size)
        assertEquals(1, database.playlistDao().observePlaylistsWithCounts().first().size)
        assertTrue(vaultManager.listSnapshots().isNotEmpty())
      } finally {
        projectZip.delete()
      }
    }

  @Test
  fun `remote build failure or mismatched apk signature deletes untrusted apk and preserves old app and data`() =
    runTest {
      database.downloadRecordDao().insertRecord(
        DownloadRecordEntity(
          originalUrl = "https://example.org/must-never-be-lost",
          platform = "YOUTUBE",
          title = "Lien sacré conservé",
          status = "COMPLETED",
        )
      )

      val projectZip = File(context.cacheDir, "aistudio_fail_case.zip")
      val apkBytes = "ROGUE_SIGNED_APK_BYTES".toByteArray(Charsets.UTF_8)
      val artifactBytes = buildZipArtifactBytes(apkBytes)
      val createdIsoNow =
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
          timeZone = TimeZone.getTimeZone("UTC")
        }.format(Date(System.currentTimeMillis() + 5_000L))

      var remoteConclusion = "failure"

      val interceptor = Interceptor { chain ->
        val req = chain.request()
        val path = req.url.encodedPath
        val body: ByteArray
        val code: Int
        val contentType: String

        when {
          req.method == "GET" && path.endsWith("/git/ref/heads/achourius-auto-build") -> {
            code = 200; contentType = "application/json"
            body = """{"object":{"sha":"h1"}}""".toByteArray()
          }
          req.method == "GET" && path.endsWith("/git/commits/h1") -> {
            code = 200; contentType = "application/json"
            body = """{"tree":{"sha":"t1"}}""".toByteArray()
          }
          req.method == "GET" && path.endsWith("/git/trees/t1") -> {
            code = 200; contentType = "application/json"
            body = """{"tree":[]}""".toByteArray()
          }
          req.method == "POST" && path.endsWith("/git/blobs") -> {
            code = 201; contentType = "application/json"
            body = """{"sha":"b1"}""".toByteArray()
          }
          req.method == "POST" && path.endsWith("/git/trees") -> {
            code = 201; contentType = "application/json"
            body = """{"sha":"nt1"}""".toByteArray()
          }
          req.method == "POST" && path.endsWith("/git/commits") -> {
            code = 201; contentType = "application/json"
            body = """{"sha":"nc1"}""".toByteArray()
          }
          req.method == "PATCH" && path.endsWith("/git/refs/heads/achourius-auto-build") -> {
            code = 200; contentType = "application/json"
            body = """{"object":{"sha":"nc1"}}""".toByteArray()
          }
          req.method == "POST" && path.endsWith("/dispatches") -> {
            code = 204; contentType = "application/json"; body = ByteArray(0)
          }
          req.method == "GET" && path.endsWith("/runs") -> {
            code = 200; contentType = "application/json"
            body =
              JSONObject()
                .put(
                  "workflow_runs",
                  JSONArray().put(
                    JSONObject()
                      .put("id", 44L)
                      .put("run_number", 9)
                      .put("status", "completed")
                      .put("conclusion", remoteConclusion)
                      .put("html_url", "https://github.com/a/r/actions/runs/44")
                      .put("created_at", createdIsoNow)
                  ),
                )
                .toString()
                .toByteArray()
          }
          req.method == "GET" && path.endsWith("/actions/runs/44/artifacts") -> {
            code = 200; contentType = "application/json"
            body =
              JSONObject()
                .put(
                  "artifacts",
                  JSONArray().put(
                    JSONObject()
                      .put("id", 99L)
                      .put("name", RemoteBuildWorkflowTemplate.ARTIFACT_NAME)
                      .put("expired", false)
                      .put("archive_download_url", "https://api.github.test/artifacts/99/zip")
                  ),
                )
                .toString()
                .toByteArray()
          }
          req.method == "GET" && path.endsWith("/artifacts/99/zip") -> {
            code = 200; contentType = "application/zip"; body = artifactBytes
          }
          else -> {
            code = 404; contentType = "application/json"; body = """{"message":"not found"}""".toByteArray()
          }
        }

        Response.Builder()
          .request(req)
          .protocol(Protocol.HTTP_1_1)
          .code(code)
          .message("OK")
          .body(body.toResponseBody(contentType.toMediaType()))
          .build()
      }

      val rogueApkInspector =
        object : ApkArchiveInspector {
          override fun readInstalledIdentity(): Result<InstalledAppIdentity> =
            Result.success(baseInstalledIdentity())

          override fun inspectCandidateApk(
            sourceUri: Uri,
            displayFileName: String,
          ): Result<CandidateApkMetadata> =
            Result.success(
              CandidateApkMetadata(
                fileName = displayFileName,
                fileSizeBytes = apkBytes.size.toLong(),
                fileSha256 = sha256Hex(apkBytes),
                packageName = "com.aistudio.achourius.dlkwmz",
                versionCode = 2L,
                versionName = "1.1.0",
                minSdkVersion = 24,
                targetSdkVersion = 36,
                signingCertSha256List = listOf(rogueCertSha), // Mismatched signing key!
              )
            )
        }

      try {
        writeSampleProjectZip(projectZip, versionCode = 2, versionName = "1.1.0")
        val orchestrator =
          RemoteUpdateOrchestrator(
            context = context,
            repository = repository,
            apkInspector = rogueApkInspector,
            gitHubClient =
              GitHubActionsUpdateClient(
                httpClient = OkHttpClient.Builder().addInterceptor(interceptor).build(),
                apiBaseUrl = "https://api.github.test",
                pollIntervalMs = 5L,
              ),
            configStore = RemoteUpdateConfigStore(context, tokenCipher = testTokenCipher),
          )
        val config = RemoteBuildConfig(owner = "achourius", repo = "repo")
        assertTrue(orchestrator.saveConfig(config, "ghp_test"))

        orchestrator.inspectSelectedZip(Uri.fromFile(projectZip), "aistudio_fail_case.zip")

        // Case A: GitHub Actions build fails remotely
        val failedBuild = orchestrator.executeRemoteBuildAndVerify(config) {}
        assertEquals(RemoteUpdateStage.FAILED_PRESERVED, failedBuild.stage)
        assertNull(failedBuild.verifiedApkPath)
        assertEquals(1, database.downloadRecordDao().observeAllRecords().first().size)

        // Case B: Build succeeds remotely, but APK has mismatched signature
        remoteConclusion = "success"
        val rejectedSignature = orchestrator.executeRemoteBuildAndVerify(config) {}
        assertEquals(RemoteUpdateStage.FAILED_PRESERVED, rejectedSignature.stage)
        assertNull(rejectedSignature.verifiedApkPath)
        assertFalse(rejectedSignature.verificationReport?.allowed ?: true)
        assertEquals(1, database.downloadRecordDao().observeAllRecords().first().size)
      } finally {
        projectZip.delete()
      }
    }

  @Test
  fun `remote update card renders configuration zip selection and preserved failure banner`() {
    var cancelledClicked = false
    composeRule.setContent {
      AchouriusTheme {
        RemoteUpdateCard(
          config = RemoteBuildConfig(owner = "achourius", repo = "achourius-app"),
          hasToken = true,
          tokenHint = "ghp_••••5678",
          isTestingConnection = false,
          connectionStatus = "Connexion vérifiée",
          sessionState =
            RemoteUpdateSessionState(
              stage = RemoteUpdateStage.FAILED_PRESERVED,
              statusMessage = "La compilation distante a échoué.",
              errorMessage = "Erreur Gradle distante.",
            ),
          onSaveConfig = { _, _ -> },
          onClearToken = {},
          onTestConnection = { _, _ -> },
          onInspectZip = { _, _ -> },
          onTriggerRemoteBuild = { _, _ -> },
          onCancelRemoteBuild = { cancelledClicked = true },
          onInstallVerifiedApk = {},
          onShowMessage = {},
        )
      }
    }

    composeRule.onNodeWithTag("remote_update_card").assertIsDisplayed()
    composeRule.onNodeWithTag("select_project_zip_button").assertIsDisplayed()
    composeRule.onNodeWithTag("remote_update_error_banner").assertIsDisplayed()
    composeRule.onNodeWithTag("remote_config_toggle_button").performClick()
    composeRule.onNodeWithTag("remote_owner_input").assertIsDisplayed()
    composeRule.onNodeWithTag("remote_repo_input").assertIsDisplayed()
    assertFalse(cancelledClicked)
  }
}
