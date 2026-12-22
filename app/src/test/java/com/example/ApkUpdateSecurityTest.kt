package com.example

import android.content.Context
import androidx.core.net.toUri
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AndroidApkArchiveInspector
import com.example.data.local.ApkUpdateVerifier
import com.example.data.local.CandidateApkMetadata
import com.example.data.local.InstalledAppIdentity
import com.example.data.local.UpdateRejectionReason
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ApkUpdateSecurityTest {

  private val releaseKeySha =
    "a1b2c3d4e5f60718293a4b5c6d7e8f90a1b2c3d4e5f60718293a4b5c6d7e8f90"
  private val rogueKeySha =
    "ffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffff"
  private val validApkSha =
    "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"

  private fun installedIdentity(sdkInt: Int = 34): InstalledAppIdentity =
    InstalledAppIdentity(
      packageName = "com.aistudio.achourius.dlkwmz",
      versionCode = 1L,
      versionName = "1.0.0",
      androidSdkInt = sdkInt,
      signingCertSha256List = listOf(releaseKeySha),
      pinnedKeySha256 = releaseKeySha,
    )

  private fun validCandidate(): CandidateApkMetadata =
    CandidateApkMetadata(
      fileName = "achourius_v1.1.0.apk",
      fileSizeBytes = 12_500_000L,
      fileSha256 = validApkSha,
      packageName = "com.aistudio.achourius.dlkwmz",
      versionCode = 2L,
      versionName = "1.1.0",
      minSdkVersion = 24,
      targetSdkVersion = 36,
      signingCertSha256List = listOf(releaseKeySha),
    )

  @Test
  fun `accepts valid update with matching package release signature version upgrade and sha256`() {
    val report =
      ApkUpdateVerifier.verify(
        installed = installedIdentity(),
        candidate = validCandidate(),
        expectedFileSha256 = validApkSha,
      )
    assertTrue(report.allowed)
    assertTrue(report.rejectionReasons.isEmpty())
    assertEquals(6, report.checks.size)
    assertTrue(report.checks.all { it.passed })
  }

  @Test
  fun `strictly refuses update signed with a different key and never auto uninstalls`() {
    val rogueCandidate = validCandidate().copy(signingCertSha256List = listOf(rogueKeySha))
    val report =
      ApkUpdateVerifier.verify(
        installed = installedIdentity(),
        candidate = rogueCandidate,
        expectedFileSha256 = validApkSha,
      )
    assertFalse(report.allowed)
    assertTrue(report.rejectionReasons.contains(UpdateRejectionReason.SIGNATURE_MISMATCH))
    assertTrue(report.antiUninstallNotice.contains("désinstallation", ignoreCase = true))
  }

  @Test
  fun `refuses unsigned apk wrong package name and missing expected sha256`() {
    val badApk =
      validCandidate().copy(
        packageName = "com.rogue.fakeapp",
        signingCertSha256List = emptyList(),
      )
    val report = ApkUpdateVerifier.verify(installedIdentity(), badApk)
    assertFalse(report.allowed)
    assertTrue(report.rejectionReasons.contains(UpdateRejectionReason.WRONG_PACKAGE_NAME))
    assertTrue(report.rejectionReasons.contains(UpdateRejectionReason.UNSIGNED_APK))
    assertTrue(report.rejectionReasons.contains(UpdateRejectionReason.MISSING_EXPECTED_SHA256))
  }

  @Test
  fun `refuses equal versionCode and mismatched release cert anchor`() {
    val equalCode = validCandidate().copy(versionCode = installedIdentity().versionCode)
    val equalReport =
      ApkUpdateVerifier.verify(
        installed = installedIdentity(),
        candidate = equalCode,
        expectedFileSha256 = validApkSha,
      )
    assertFalse(equalReport.allowed)
    assertTrue(equalReport.rejectionReasons.contains(UpdateRejectionReason.VERSION_DOWNGRADE))

    val anchorMismatchReport =
      ApkUpdateVerifier.verify(
        installed = installedIdentity(),
        candidate = validCandidate(),
        expectedFileSha256 = validApkSha,
        expectedReleaseCertSha256 = rogueKeySha,
      )
    assertFalse(anchorMismatchReport.allowed)
    assertTrue(anchorMismatchReport.rejectionReasons.contains(UpdateRejectionReason.SIGNATURE_MISMATCH))

    val anchorMatchReport =
      ApkUpdateVerifier.verify(
        installed = installedIdentity(),
        candidate = validCandidate(),
        expectedFileSha256 = validApkSha,
        expectedReleaseCertSha256 = releaseKeySha,
      )
    assertTrue(anchorMatchReport.allowed)
  }

  @Test
  fun `refuses versionCode downgrade invalid versionName incompatible minSdk and wrong sha256`() {
    val installed = installedIdentity(sdkInt = 28).copy(versionCode = 5L, versionName = "2.0.0")
    val badUpdate =
      validCandidate().copy(
        versionCode = 3L,
        versionName = "   ",
        minSdkVersion = 31,
        targetSdkVersion = 36,
      )
    val report =
      ApkUpdateVerifier.verify(
        installed = installed,
        candidate = badUpdate,
        expectedFileSha256 = "9999999999abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
      )
    assertFalse(report.allowed)
    assertTrue(report.rejectionReasons.contains(UpdateRejectionReason.VERSION_DOWNGRADE))
    assertTrue(report.rejectionReasons.contains(UpdateRejectionReason.INVALID_VERSION_NAME))
    assertTrue(report.rejectionReasons.contains(UpdateRejectionReason.INCOMPATIBLE_ANDROID_SDK))
    assertTrue(report.rejectionReasons.contains(UpdateRejectionReason.SHA256_MISMATCH))
  }

  @Test
  fun `rejects corrupted non-apk file cleanly without crashing`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val inspector = AndroidApkArchiveInspector(context)

    val identity = inspector.readInstalledIdentity()
    assertTrue(identity.isSuccess)
    assertEquals(context.packageName, identity.getOrThrow().packageName)

    val bogusFile = File(context.cacheDir, "corrupt_update.apk").apply {
      writeText("NOT_A_VALID_APK_BINARY")
    }
    try {
      val result = inspector.inspectCandidateApk(bogusFile.toUri(), "corrupt_update.apk")
      assertTrue(result.isFailure)
    } finally {
      bogusFile.delete()
    }
  }
}
