package com.example

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AchouriusDatabase
import com.example.data.local.ApkArchiveInspector
import com.example.data.local.ApkUpdateVerifier
import com.example.data.local.CandidateApkMetadata
import com.example.data.local.DataVaultManager
import com.example.data.local.DownloadRecordEntity
import com.example.data.local.DownloadRepository
import com.example.data.local.InstalledAppIdentity
import com.example.data.local.UserPreferencesRepository
import com.example.data.update.AndroidApkInstaller
import com.example.data.update.ApkInstallAction
import com.example.data.update.GitHubOtaReleaseClient
import com.example.data.update.OtaManifestParser
import com.example.data.update.OtaReleaseManifest
import com.example.data.update.OtaStage
import com.example.data.update.OtaUpdateManager
import com.example.data.update.OtaUpdateState
import com.example.data.update.RemoteBuildConfig
import com.example.data.update.RemoteBuildWorkflowTemplate
import com.example.data.update.RemoteUpdateConfigStore
import android.util.Base64
import com.example.ui.components.OtaUpdateCard
import com.example.ui.theme.AchouriusTheme
import com.google.crypto.tink.subtle.Ed25519Sign
import java.io.File
import java.security.MessageDigest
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
class OtaPipelineAndManifestTest {

  @get:Rule val composeRule = createComposeRule()

  private lateinit var context: Context
  private lateinit var database: AchouriusDatabase
  private lateinit var vaultManager: DataVaultManager
  private lateinit var repository: DownloadRepository

  private val releaseCertSha =
    "cccccccccccccccccccccccccccccccccccccccccccccccccccccccccccccccc"
  private val rogueCertSha =
    "dddddddddddddddddddddddddddddddddddddddddddddddddddddddddddddddd"

  @Before
  fun setUp() {
    clearRobolectricFileProviderCache()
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

  private fun clearRobolectricFileProviderCache() {
    runCatching {
      val field = androidx.core.content.FileProvider::class.java.getDeclaredField("sCache")
      field.isAccessible = true
      (field.get(null) as? MutableMap<*, *>)?.clear()
    }
  }

  @After
  fun tearDown() {
    database.close()
    context.getSharedPreferences(RemoteUpdateConfigStore.PREFS_NAME, Context.MODE_PRIVATE)
      .edit()
      .clear()
      .commit()
  }

  private fun installedIdentity(): InstalledAppIdentity =
    InstalledAppIdentity(
      packageName = "com.aistudio.achourius.dlkwmz",
      versionCode = 1L,
      versionName = "1.0.0",
      androidSdkInt = 35,
      signingCertSha256List = listOf(releaseCertSha),
      pinnedKeySha256 = releaseCertSha,
    )

  private fun sha256Hex(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

  @Test
  fun `workflow template includes push trigger 5-secret validation apksigner aapt2 ed25519 signature scrubbing and 4 release assets`() {
    val yaml = RemoteBuildWorkflowTemplate.workflowYaml
    assertTrue(yaml.contains("push:"))
    assertTrue(yaml.contains("workflow_dispatch:"))
    assertTrue(yaml.contains("contents: write"))
    assertTrue(yaml.contains(":app:testDebugUnitTest"))
    assertTrue(yaml.contains(":app:compileReleaseKotlin"))
    assertTrue(yaml.contains("RELEASE_KEYSTORE_BASE64"))
    assertTrue(yaml.contains("STORE_PASSWORD"))
    assertTrue(yaml.contains("KEY_PASSWORD"))
    assertTrue(yaml.contains("EXPECTED_RELEASE_CERT_SHA256"))
    assertTrue(yaml.contains("OTA_MANIFEST_PRIVATE_KEY"))
    assertTrue(yaml.contains("CN=Android Debug"))
    assertTrue(yaml.contains("aapt2"))
    assertTrue(yaml.contains("exc.code == 404"))
    assertTrue(yaml.contains("openssl pkeyutl -sign -rawin"))
    assertTrue(yaml.contains("openssl pkeyutl -verify -pubin -rawin"))
    assertTrue(yaml.contains("-PachouriusVersionCode="))
    assertTrue(yaml.contains("shred -u"))
    assertTrue(yaml.contains("ota-manifest.json"))
    assertTrue(yaml.contains("ota-manifest.json.sig"))
    assertTrue(yaml.contains("gh release create"))
    assertFalse(yaml.contains("echo \"\$STORE_PASSWORD\""))
    assertFalse(yaml.contains("echo \"\$KEY_PASSWORD\""))
  }

  @Test
  fun `ota manifest parser validates schema enforces https and evaluates compatibility`() {
    val validSha = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"
    val json =
      JSONObject()
        .put("version", "1.2.0")
        .put("buildNumber", 5)
        .put("releaseDate", "2026-12-14T11:40:00Z")
        .put("releaseNotes", "- Extraction optimisée\n- Lecteur Media3 amélioré")
        .put(
          "downloadUrl",
          "https://github.com/achourius/app/releases/download/v1.2.0-b5/achourius.apk",
        )
        .put("sha256", validSha)
        .put("packageName", "com.aistudio.achourius.dlkwmz")
        .put("minSdk", 24)
        .put("signingCertSha256", releaseCertSha)
        .toString()

    val manifest = OtaManifestParser.parse(json).getOrThrow()
    assertEquals("1.2.0", manifest.version)
    assertEquals(5L, manifest.buildNumber)
    assertEquals(validSha, manifest.sha256)

    val preflight = OtaManifestParser.evaluateCompatibility(installedIdentity(), manifest)
    assertTrue(preflight.isCompatible)
    assertTrue(preflight.isUpdateNewer)

    // Plain HTTP URL must be rejected
    val insecureJson = json.replace("https:", "http:")
    assertTrue(OtaManifestParser.parse(insecureJson).isFailure)

    // Rogue cert fingerprint in manifest must fail preflight compatibility
    val rogueManifest = manifest.copy(expectedSigningCertSha256 = rogueCertSha)
    val roguePreflight = OtaManifestParser.evaluateCompatibility(installedIdentity(), rogueManifest)
    assertFalse(roguePreflight.isCompatible)

    // Missing packageName or signingCertSha256 must fail parsing
    val noPkg = JSONObject(json).apply { remove("packageName") }.toString()
    assertTrue(OtaManifestParser.parse(noPkg).isFailure)
    val noCert = JSONObject(json).apply { remove("signingCertSha256") }.toString()
    assertTrue(OtaManifestParser.parse(noCert).isFailure)
  }

  @Test
  fun `end to end ota checker fetches github release manifest verifies sha256 and signature and preserves data`() =
    runTest {
      database.downloadRecordDao().insertRecord(
        DownloadRecordEntity(
          originalUrl = "https://vimeo.com/123456789",
          platform = "VIMEO",
          title = "Archive utilisateur précieuse",
          status = "COMPLETED",
        )
      )
      repository.createPlaylist("Liste conservée OTA")

      val apkBytes = "SIGNED_RELEASE_APK_V1_0_3_BUILD_4".toByteArray(Charsets.UTF_8)
      val apkSha = sha256Hex(apkBytes)
      val manifestJson =
        JSONObject()
          .put("version", "1.0.3")
          .put("buildNumber", 4)
          .put("releaseDate", "2026-12-14T11:45:00Z")
          .put("releaseNotes", "Correctifs et performances OTA.")
          .put(
            "downloadUrl",
            "https://github.test/achourius/repo/releases/download/v1.0.3-b4/achourius-v1.0.3-b4.apk",
          )
          .put("sha256", apkSha)
          .put("packageName", "com.aistudio.achourius.dlkwmz")
          .put("minSdk", 24)
          .put("apkFileName", "achourius-v1.0.3-b4.apk")
          .put("apkSizeBytes", apkBytes.size)
          .put("signingCertSha256", releaseCertSha)
          .toString()

      val keyPair = Ed25519Sign.KeyPair.newKeyPair()
      val signer = Ed25519Sign(keyPair.privateKey)
      val pubKeyB64 = Base64.encodeToString(keyPair.publicKey, Base64.NO_WRAP)
      val manifestRawBytes = manifestJson.toByteArray(Charsets.UTF_8)
      val manifestSigB64 = Base64.encodeToString(signer.sign(manifestRawBytes), Base64.NO_WRAP)

      val interceptor = Interceptor { chain ->
        val req = chain.request()
        val urlStr = req.url.toString()
        val code: Int
        val contentType: String
        val body: ByteArray

        when {
          urlStr.endsWith("/releases/latest") -> {
            code = 200
            contentType = "application/json"
            body =
              JSONObject()
                .put("tag_name", "v1.0.3-b4")
                .put(
                  "assets",
                  JSONArray()
                    .put(
                      JSONObject()
                        .put("name", RemoteBuildWorkflowTemplate.OTA_MANIFEST_ASSET_NAME)
                        .put(
                          "browser_download_url",
                          "https://github.test/achourius/repo/releases/download/v1.0.3-b4/ota-manifest.json",
                        )
                    )
                    .put(
                      JSONObject()
                        .put("name", RemoteBuildWorkflowTemplate.OTA_MANIFEST_SIG_ASSET_NAME)
                        .put(
                          "browser_download_url",
                          "https://github.test/achourius/repo/releases/download/v1.0.3-b4/ota-manifest.json.sig",
                        )
                    )
                    .put(
                      JSONObject()
                        .put("name", "achourius-v1.0.3-b4.apk")
                        .put(
                          "browser_download_url",
                          "https://github.test/achourius/repo/releases/download/v1.0.3-b4/achourius-v1.0.3-b4.apk",
                        )
                    ),
                )
                .toString()
                .toByteArray()
          }
          urlStr.endsWith("/ota-manifest.json") -> {
            code = 200
            contentType = "application/json"
            body = manifestRawBytes
          }
          urlStr.endsWith("/ota-manifest.json.sig") -> {
            code = 200
            contentType = "application/octet-stream"
            body = manifestSigB64.toByteArray(Charsets.UTF_8)
          }
          urlStr.endsWith("/achourius-v1.0.3-b4.apk") -> {
            code = 200
            contentType = "application/vnd.android.package-archive"
            body = apkBytes
          }
          else -> {
            code = 404
            contentType = "application/json"
            body = """{"message":"not found"}""".toByteArray()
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

      val fakeInspector =
        object : ApkArchiveInspector {
          override fun readInstalledIdentity(): Result<InstalledAppIdentity> =
            Result.success(installedIdentity())

          override fun inspectCandidateApk(
            sourceUri: Uri,
            displayFileName: String,
          ): Result<CandidateApkMetadata> {
            val readBytes = context.contentResolver.openInputStream(sourceUri)!!.use { it.readBytes() }
            return Result.success(
              CandidateApkMetadata(
                fileName = displayFileName,
                fileSizeBytes = readBytes.size.toLong(),
                fileSha256 = sha256Hex(readBytes),
                packageName = "com.aistudio.achourius.dlkwmz",
                versionCode = 4L,
                versionName = "1.0.3",
                minSdkVersion = 24,
                targetSdkVersion = 36,
                signingCertSha256List = listOf(releaseCertSha),
              )
            )
          }
        }

      val manager =
        OtaUpdateManager(
          context = context,
          repository = repository,
          apkInspector = fakeInspector,
          otaClient =
            GitHubOtaReleaseClient(
              httpClient = OkHttpClient.Builder().addInterceptor(interceptor).build(),
              apiBaseUrl = "https://api.github.test",
              otaPublicKeyEncoded = { pubKeyB64 },
              extraAllowedDownloadHosts = setOf("github.test"),
            ),
        )

      val config = RemoteBuildConfig(owner = "achourius", repo = "repo")
      val checkState = manager.checkForUpdates(config)
      assertEquals(OtaStage.UPDATE_AVAILABLE, checkState.stage)
      assertNotNull(checkState.manifest)

      val finalState = manager.downloadAndVerifyOtaApk(config, checkState.manifest!!) {}
      assertEquals(OtaStage.READY_TO_INSTALL, finalState.stage)
      assertTrue(finalState.preUpdateSnapshotCreated)
      assertNotNull(finalState.verifiedApkPath)
      val apkFile = File(finalState.verifiedApkPath!!)
      assertTrue(apkFile.exists())

      val installAction =
        AndroidApkInstaller.prepareInstallAction(
          context = context,
          apkFile = apkFile,
          apkInspector = fakeInspector,
          expectedFileSha256 = apkSha,
          expectedCertSha256 = releaseCertSha,
          bypassPermissionCheckForTest = true,
        ).getOrThrow()
      assertTrue(installAction is ApkInstallAction.ReadyToLaunchInstaller)
      val launchIntent = (installAction as ApkInstallAction.ReadyToLaunchInstaller).installIntent
      assertEquals(Intent.ACTION_VIEW, launchIntent.action)
      assertEquals("application/vnd.android.package-archive", launchIntent.type)

      assertEquals(1, database.downloadRecordDao().observeAllRecords().first().size)
      assertEquals(1, database.playlistDao().observePlaylistsWithCounts().first().size)
      assertTrue(vaultManager.listSnapshots().isNotEmpty())
    }

  @Test
  fun `ota download rejects sha256 tampering cleanly and keeps installed version intact`() = runTest {
    database.downloadRecordDao().insertRecord(
      DownloadRecordEntity(
        originalUrl = "https://example.com/keep-safe",
        platform = "GENERIC",
        title = "Donnée protégée OTA",
        status = "COMPLETED",
      )
    )

    val expectedBytes = "ORIGINAL_CLEAN_APK".toByteArray(Charsets.UTF_8)
    val tamperedBytes = "CORRUPTED_TAMPERED_APK".toByteArray(Charsets.UTF_8)
    val manifest =
      OtaReleaseManifest(
        version = "1.0.4",
        buildNumber = 5L,
        releaseDate = "2026-12-14T12:00:00Z",
        releaseNotes = "Release",
        downloadUrl = "https://github.test/achourius/repo/releases/download/v1.0.4-b5/app.apk",
        sha256 = sha256Hex(expectedBytes),
        packageName = "com.aistudio.achourius.dlkwmz",
        minSdk = 24,
        expectedSigningCertSha256 = releaseCertSha,
      )

    val interceptor = Interceptor { chain ->
      Response.Builder()
        .request(chain.request())
        .protocol(Protocol.HTTP_1_1)
        .code(200)
        .message("OK")
        .body(tamperedBytes.toResponseBody("application/octet-stream".toMediaType()))
        .build()
    }

    val manager =
      OtaUpdateManager(
        context = context,
        repository = repository,
        apkInspector =
          object : ApkArchiveInspector {
            override fun readInstalledIdentity(): Result<InstalledAppIdentity> =
              Result.success(installedIdentity())

            override fun inspectCandidateApk(
              sourceUri: Uri,
              displayFileName: String,
            ): Result<CandidateApkMetadata> = error("Should never even inspect tampered SHA-256 APK")
          },
        otaClient =
          GitHubOtaReleaseClient(
            httpClient = OkHttpClient.Builder().addInterceptor(interceptor).build(),
            apiBaseUrl = "https://api.github.test",
            extraAllowedDownloadHosts = setOf("github.test"),
          ),
      )

    val result = manager.downloadAndVerifyOtaApk(RemoteBuildConfig(owner = "achourius", repo = "repo"), manifest) {}
    assertEquals(OtaStage.FAILED_PRESERVED, result.stage)
    assertNull(result.verifiedApkPath)
    assertTrue(result.statusMessage.contains("SHA-256", ignoreCase = true))
    assertEquals(1, database.downloadRecordDao().observeAllRecords().first().size)
  }

  @Test
  fun `ota client refuses missing signature tampered manifest and never leaks pat to custom host`() =
    runTest {
      val keyPair = Ed25519Sign.KeyPair.newKeyPair()
      val signer = Ed25519Sign(keyPair.privateKey)
      val pubKeyB64 = Base64.encodeToString(keyPair.publicKey, Base64.NO_WRAP)

      val manifestJson =
        JSONObject()
          .put("version", "2.0.0")
          .put("buildNumber", 10)
          .put("releaseDate", "2026-12-20T00:00:00Z")
          .put("releaseNotes", "Note")
          .put("downloadUrl", "https://github.com/achourius/repo/releases/download/v2.0.0-b10/app.apk")
          .put("sha256", "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef")
          .put("packageName", "com.aistudio.achourius.dlkwmz")
          .put("signingCertSha256", releaseCertSha)
          .toString()
      val rawBytes = manifestJson.toByteArray(Charsets.UTF_8)
      val sigB64 = Base64.encodeToString(signer.sign(rawBytes), Base64.NO_WRAP)

      var sawAuthHeaderOnCustomHost = false
      var returnSig = true
      var tamperManifest = false

      val interceptor = Interceptor { chain ->
        val req = chain.request()
        if (req.url.host == "custom-ota.example.org" && req.header("Authorization") != null) {
          sawAuthHeaderOnCustomHost = true
        }
        val (code, body) =
          when {
            req.url.encodedPath.endsWith(".sig") ->
              if (returnSig) 200 to sigB64.toByteArray(Charsets.UTF_8) else 404 to ByteArray(0)
            else ->
              200 to (if (tamperManifest) manifestJson.replace("Note", "Tampered") else manifestJson).toByteArray(Charsets.UTF_8)
          }
        Response.Builder()
          .request(req)
          .protocol(Protocol.HTTP_1_1)
          .code(code)
          .message(if (code == 200) "OK" else "Not Found")
          .body(body.toResponseBody("application/octet-stream".toMediaType()))
          .build()
      }

      val client =
        GitHubOtaReleaseClient(
          httpClient = OkHttpClient.Builder().addInterceptor(interceptor).build(),
          apiBaseUrl = "https://api.github.com",
          otaPublicKeyEncoded = { pubKeyB64 },
        )
      val customConfig =
        RemoteBuildConfig(otaManifestUrl = "https://custom-ota.example.org/ota-manifest.json")

      // Valid signed fetch succeeds and NEVER sends PAT to custom host
      val fetched = client.fetchLatestManifest(customConfig, "ghp_super_secret_token")
      assertEquals("2.0.0", fetched.version)
      assertFalse(sawAuthHeaderOnCustomHost)

      // Missing detached signature fails closed
      returnSig = false
      val missingSigResult = runCatching { client.fetchLatestManifest(customConfig, null) }
      assertTrue(missingSigResult.isFailure)

      // Tampered manifest bytes fail closed
      returnSig = true
      tamperManifest = true
      val tamperedResult = runCatching { client.fetchLatestManifest(customConfig, null) }
      assertTrue(tamperedResult.isFailure)

      // Unconfigured public key fails closed
      val noKeyClient =
        GitHubOtaReleaseClient(
          httpClient = OkHttpClient.Builder().addInterceptor(interceptor).build(),
          apiBaseUrl = "https://api.github.com",
          otaPublicKeyEncoded = { "" },
        )
      tamperManifest = false
      assertTrue(runCatching { noKeyClient.fetchLatestManifest(customConfig, null) }.isFailure)
    }

  @Test
  fun `ota update card displays release manifest triggers check download and verified install`() {
    var checkClicked = false
    var downloadClicked = false
    val sampleManifest =
      OtaReleaseManifest(
        version = "1.2.0",
        buildNumber = 7L,
        releaseDate = "2026-12-14T12:00:00Z",
        releaseNotes = "Pipeline GitHub Releases actif",
        downloadUrl = "https://github.com/achourius/repo/releases/download/v1.2.0-b7/app.apk",
        sha256 = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
      )

    composeRule.setContent {
      AchouriusTheme {
        OtaUpdateCard(
          config = RemoteBuildConfig(owner = "achourius", repo = "repo"),
          installedIdentity = installedIdentity(),
          otaState =
            OtaUpdateState(
              stage = OtaStage.UPDATE_AVAILABLE,
              installedVersionCode = 1L,
              installedVersionName = "1.0.0",
              manifest = sampleManifest,
            ),
          onCheckOtaUpdate = { checkClicked = true },
          onDownloadAndVerifyOta = { downloadClicked = true },
          onCancelOta = {},
          onInstallVerifiedOtaApk = {},
        )
      }
    }

    composeRule.onNodeWithTag("ota_update_card").assertIsDisplayed()
    composeRule.onNodeWithTag("ota_manifest_details").assertIsDisplayed()
    composeRule.onNodeWithText("Pipeline GitHub Releases actif", substring = true).assertIsDisplayed()
    composeRule.onNodeWithTag("check_ota_update_button").performClick()
    composeRule.onNodeWithTag("download_verify_ota_apk_button").performClick()
    assertTrue(checkClicked)
    assertTrue(downloadClicked)
  }
}
