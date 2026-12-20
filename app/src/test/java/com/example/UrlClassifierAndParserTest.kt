package com.example

import com.example.data.extractor.HtmlMetadataParser
import com.example.data.extractor.UrlClassifier
import com.example.model.PlatformType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class UrlClassifierAndParserTest {

  @Test
  fun `detects all supported platforms accurately`() {
    assertEquals(PlatformType.YOUTUBE, UrlClassifier.detectPlatform("https://youtu.be/abc123"))
    assertEquals(
      PlatformType.YOUTUBE,
      UrlClassifier.detectPlatform("https://www.youtube.com/shorts/xyz789"),
    )
    assertEquals(PlatformType.FACEBOOK, UrlClassifier.detectPlatform("https://fb.watch/abc123/"))
    assertEquals(
      PlatformType.INSTAGRAM,
      UrlClassifier.detectPlatform("https://www.instagram.com/reel/Cxyz123/"),
    )
    assertEquals(
      PlatformType.THREADS,
      UrlClassifier.detectPlatform("https://www.threads.net/@user/post/ABC123"),
    )
    assertEquals(
      PlatformType.X_TWITTER,
      UrlClassifier.detectPlatform("https://x.com/user/status/1234567890"),
    )
    assertEquals(PlatformType.PINTEREST, UrlClassifier.detectPlatform("https://pin.it/1a2b3c"))
    assertEquals(
      PlatformType.DIRECT,
      UrlClassifier.detectPlatform("https://cdn.example.org/video/sample.mp4"),
    )
  }

  @Test
  fun `normalizes tracking parameters while preserving video IDs`() {
    val cleanedYt =
      UrlClassifier.normalizeUrl("https://www.youtube.com/watch?v=abc123&si=track999&utm_source=share")
    assertTrue(cleanedYt.contains("v=abc123"))
    assertFalse(cleanedYt.contains("si="))
    assertFalse(cleanedYt.contains("utm_source="))

    val extracted =
      UrlClassifier.extractFirstUrl("Regarde cette vidéo ! https://www.instagram.com/reel/C9x123/?igsh=abc")
    assertEquals("https://www.instagram.com/reel/C9x123/?igsh=abc", extracted)
  }

  @Test
  fun `parses opengraph jsonld and filters ads`() {
    val html =
      """
      <html>
        <head>
          <title>Page Fallback</title>
          <meta property="og:title" content="Ma Vidéo Test &amp; Démo" />
          <meta property="og:video:secure_url" content="https://cdn.example.com/media/clip.mp4" />
          <meta property="og:image" content="https://cdn.example.com/thumb.jpg" />
          <meta property="og:video" content="https://doubleclick.net/ads/promo.mp4" />
          <script type="application/ld+json">
            {"@type":"VideoObject","name":"Titre LD","contentUrl":"https:\/\/cdn.example.com\/ld_clip.mp4"}
          </script>
        </head>
        <body>
          <video><source src="https://cdn.example.com/html5.mp4" type="video/mp4" /></video>
        </body>
      </html>
      """.trimIndent()

    val parsed = HtmlMetadataParser.parse(html)
    assertEquals("Ma Vidéo Test & Démo", parsed.title)
    assertEquals(listOf("https://cdn.example.com/media/clip.mp4"), parsed.ogVideoUrls)
    assertEquals(listOf("https://cdn.example.com/ld_clip.mp4"), parsed.jsonLdVideoUrls)
    assertEquals(listOf("https://cdn.example.com/html5.mp4"), parsed.html5VideoUrls)
    assertEquals(listOf("https://cdn.example.com/thumb.jpg"), parsed.ogImageUrls)
    assertNull(parsed.ogVideoUrls.firstOrNull { it.contains("doubleclick") })
  }

  @Test
  fun `unwraps facebook linkshim and detects short links accurately`() {
    val unwrapped =
      UrlClassifier.normalizeUrl(
        "https://l.facebook.com/l.php?u=https%3A%2F%2Fwww.youtube-nocookie.com%2Fembed%2Fvid999%3Futm_source%3Dfb&h=xyz"
      )
    assertEquals("https://www.youtube-nocookie.com/embed/vid999", unwrapped)
    assertEquals("vid999", UrlClassifier.extractYouTubeVideoId(unwrapped))
    assertTrue(UrlClassifier.isLikelyShortLink("https://bit.ly/abc123"))
    assertTrue(UrlClassifier.isLikelyShortLink("https://www.facebook.com/share/r/12345/"))
    assertFalse(UrlClassifier.isLikelyShortLink("https://www.youtube.com/watch?v=abc123"))
  }
}
