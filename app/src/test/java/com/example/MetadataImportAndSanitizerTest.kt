package com.example

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.example.data.extractor.ExtractionCoordinator
import com.example.data.extractor.ExtractionRequest
import com.example.data.extractor.HttpClientProvider
import com.example.data.extractor.MetadataSanitizer
import com.example.model.ExtractedMedia
import com.example.model.ExtractionResult
import com.example.model.MediaVariant
import com.example.model.PlatformType
import com.example.ui.MainUiState
import com.example.ui.screens.DownloaderScreen
import com.example.ui.theme.AchouriusTheme
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MetadataImportAndSanitizerTest {

  @get:Rule val composeRule = createComposeRule()

  private fun textResponse(
    request: Request,
    code: Int = 200,
    contentType: String = "text/html; charset=utf-8",
    body: String = "",
    finalUrl: String? = null,
  ): Response {
    val effectiveReq =
      if (finalUrl != null) request.newBuilder().url(finalUrl).build() else request
    return Response.Builder()
      .request(effectiveReq)
      .protocol(Protocol.HTTP_1_1)
      .code(code)
      .message("HTTP $code")
      .body(body.toResponseBody(contentType.toMediaType()))
      .header("Content-Type", contentType)
      .build()
  }

  @Test
  fun `cleans html entities unicode escapes and mojibake safely`() {
    val rawTitle = """Tutoriel Vid&eacute;o \u2014 L\u0027essentiel &#x1F525; &amp;amp; Co"""
    assertEquals("Tutoriel Vidéo — L'essentiel 🔥 & Co", MetadataSanitizer.cleanTitle(rawTitle))

    val mojibake = "PrÃ©sentation dâ€™Achourius â€“ QualitÃ© optimale ðŸš€"
    assertEquals("Présentation d’Achourius – Qualité optimale 🚀", MetadataSanitizer.cleanTitle(mojibake))

    val multilineDesc = """Ligne 1 &eacute;crite\nLigne 2 \u00e0 copier\n\n\nLigne 3"""
    assertEquals(
      "Ligne 1 écrite\nLigne 2 à copier\n\nLigne 3",
      MetadataSanitizer.cleanDescription(multilineDesc),
    )
  }

  @Test
  fun `removes only leading view and reaction counters and preserves risky titles`() {
    assertEquals(
      "Recette rapide de crêpes",
      MetadataSanitizer.cleanTitle("1,2 M vues · 45 K réactions | Recette rapide de crêpes"),
    )
    assertEquals(
      "Amazing Sunset Clip",
      MetadataSanitizer.cleanTitle("38K views · 1.2K likes • Amazing Sunset Clip"),
    )
    assertEquals(
      "Tutoriel Kotlin complet",
      MetadataSanitizer.cleanTitle("12 340 j'aime - Tutoriel Kotlin complet"),
    )

    // Must NOT remove normal numbers or mid-title counters
    assertEquals("10 conseils pour apprendre Kotlin", MetadataSanitizer.cleanTitle("10 conseils pour apprendre Kotlin"))
    assertEquals("2026 Android Guide", MetadataSanitizer.cleanTitle("2026 Android Guide"))
    assertEquals("5 minutes pour comprendre", MetadataSanitizer.cleanTitle("5 minutes pour comprendre"))
    assertEquals("Mon vlog - 100K vues merci !", MetadataSanitizer.cleanTitle("Mon vlog - 100K vues merci !"))

    // Must preserve original if stripping would leave nothing meaningful
    assertEquals("15K views", MetadataSanitizer.cleanTitle("15K views"))

    // Must preserve original mixed non-Latin text without corrupting characters
    val mixedUnicode = "مرحبا بالعالم Ã 世界"
    assertEquals(mixedUnicode, MetadataSanitizer.cleanTitle(mixedUnicode))
  }

  @Test
  fun `extracts full metadata from youtube facebook and x twitter cleanly`() = runBlocking {
    val interceptor = Interceptor { chain ->
      val req = chain.request()
      val url = req.url.toString()
      when {
        url.startsWith("https://www.youtube.com/oembed") ->
          textResponse(
            req,
            contentType = "application/json",
            body = """{"title":"Titre OEmbed","author_name":"Achourius Studio"}""",
          )
        url.contains("watch?v=metaYt1") -> {
          val playerJson =
            """
            {
              "videoDetails": {
                "videoId": "metaYt1",
                "title": "Mon Cours Complet &eacute;dition 2026",
                "author": "Achourius Studio",
                "shortDescription": "Chapitre 1 : Introduction\nChapitre 2 : D\u00e9monstration compl\u00e8te.",
                "lengthSeconds": "180",
                "thumbnail": {"thumbnails": [{"url": "https://i.ytimg.com/vi/metaYt1/maxresdefault.jpg", "width": 1280}]}
              },
              "microformat": {
                "playerMicroformatRenderer": {
                  "publishDate": "2026-05-10"
                }
              },
              "playabilityStatus": {"status": "OK"},
              "streamingData": {
                "formats": [
                  {"itag": 22, "url": "https://rr1.googlevideo.com/videoplayback?itag=22", "mimeType": "video/mp4", "qualityLabel": "720p"}
                ]
              }
            }
            """.trimIndent()
          textResponse(req, body = "<html><script>var ytInitialPlayerResponse = $playerJson;</script></html>")
        }
        url.contains("facebook.com/watch/?v=556677") ->
          textResponse(
            req,
            body =
              """
              <html><head>
                <meta property="og:title" content="420 K vues · 8,5 K réactions | ConfÃ©rence Tech" />
                <meta property="og:description" content="Courte desc" />
              </head><body><script>
                var post = {
                  "id": "556677",
                  "actors": [{"name": "Tech Fr\u00e8res"}],
                  "publish_time": 1773511200,
                  "message": {"text": "Description compl\u00e8te de la conf\u00e9rence.\nAvec lien et d\u00e9tails."},
                  "preferred_thumbnail": {"image": {"uri": "https:\/\/fbcdn.net\/thumb_fb.jpg"}},
                  "browser_native_hd_url": "https:\/\/fbcdn.net\/video_fb.mp4"
                };
              </script></body></html>
              """.trimIndent(),
          )
        url == "https://x.com/user/status/999000" ->
          textResponse(
            req,
            body =
              """
              <html><head>
                <meta property="og:title" content="Annonce X" />
                <meta property="og:image" content="https://pbs.twimg.com/thumb_x.jpg" />
              </head><body>
                <script>var mp4 = "https://video.twimg.com/ext_tw_video/1/pu/vid/avc1/1280x720/clip.mp4";</script>
              </body></html>
              """.trimIndent(),
          )
        url.startsWith("https://publish.twitter.com/oembed") ->
          textResponse(
            req,
            contentType = "application/json",
            body =
              """{"author_name":"@achourius_x","html":"<blockquote class=\"twitter-tweet\"><p lang=\"fr\">Message complet sur X &amp; d&eacute;mo.<br>Deuxi&egrave;me ligne !</p>&mdash; Achourius <a href=\"https://x.com/user/status/999000\">2026-06-01</a></blockquote>"}""",
          )
        else -> textResponse(req, code = 404)
      }
    }

    val coordinator = ExtractionCoordinator(HttpClientProvider(extraInterceptors = listOf(interceptor)))

    val yt = coordinator.extract(ExtractionRequest("https://youtu.be/metaYt1")) as ExtractionResult.Success
    assertEquals("Mon Cours Complet édition 2026", yt.media.title)
    assertEquals("Chapitre 1 : Introduction\nChapitre 2 : Démonstration complète.", yt.media.description)
    assertEquals("Achourius Studio", yt.media.author)
    assertEquals("10/05/2026", yt.media.publishedAt)
    assertEquals("https://i.ytimg.com/vi/metaYt1/maxresdefault.jpg", yt.media.thumbnailUrl)
    assertEquals("https://youtu.be/metaYt1", yt.media.originalUrl)

    val fb = coordinator.extract(ExtractionRequest("https://www.facebook.com/watch/?v=556677")) as ExtractionResult.Success
    assertEquals("Conférence Tech", fb.media.title)
    assertEquals("Description complète de la conférence.\nAvec lien et détails.", fb.media.description)
    assertEquals("Tech Frères", fb.media.author)
    assertTrue(!fb.media.publishedAt.isNullOrBlank())
    assertEquals("https://fbcdn.net/thumb_fb.jpg", fb.media.thumbnailUrl)

    val x = coordinator.extract(ExtractionRequest("https://x.com/user/status/999000")) as ExtractionResult.Success
    assertEquals("@achourius_x", x.media.author)
    assertEquals("Message complet sur X & démo.\nDeuxième ligne !", x.media.description)
    assertEquals("01/06/2026", x.media.publishedAt)
  }

  @Test
  fun `ui copies full description and opens original link in browser`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    var openedBrowserUrl: String? = null
    var lastMessage: String? = null

    val sampleMedia =
      ExtractedMedia(
        originalUrl = "https://youtu.be/orig123?si=keep_test",
        canonicalUrl = "https://www.youtube.com/watch?v=orig123",
        platform = PlatformType.YOUTUBE,
        title = "Titre exact nettoyé",
        description = "Voici la description complète avec accents éàù et saut de ligne.\nDeuxième ligne.",
        author = "Chaîne Démo",
        publishedAt = "12/06/2026",
        thumbnailUrl = "https://i.ytimg.com/vi/orig123/hqdefault.jpg",
        variants =
          listOf(
            MediaVariant(
              id = "v1",
              label = "Vidéo 720p (mp4)",
              quality = "720p",
              mimeType = "video/mp4",
              extension = "mp4",
              url = "https://cdn.example.com/v.mp4",
            )
          ),
      )

    composeRule.setContent {
      AchouriusTheme {
        DownloaderScreen(
          uiState =
            MainUiState(
              urlInput = sampleMedia.originalUrl,
              extractionResult = ExtractionResult.Success(sampleMedia),
              selectedVariantId = "v1",
            ),
          activeRecords = emptyList(),
          autoClipboardDetect = false,
          onUrlChanged = {},
          onClearUrl = {},
          onAnalyze = { _, _ -> },
          onSelectVariant = {},
          onDownloadSelected = {},
          onPauseDownload = {},
          onResumeDownload = {},
          onOpenInBrowser = { url -> openedBrowserUrl = url },
          onRequestNotificationPermission = {},
          onShowMessage = { msg -> lastMessage = msg },
        )
      }
    }

    composeRule.onNodeWithTag("downloader_list").performScrollToNode(hasTestTag("extraction_success_card"))
    composeRule.onNodeWithText("Titre exact nettoyé").assertIsDisplayed()
    composeRule.onNodeWithText("Chaîne Démo").assertIsDisplayed()
    composeRule.onNodeWithText("12/06/2026").assertIsDisplayed()
    composeRule.onNodeWithTag("extracted_description_text").assertIsDisplayed()

    composeRule.onNodeWithTag("copy_description_button").performClick()
    val copied = cm.primaryClip?.getItemAt(0)?.text?.toString()
    assertEquals(sampleMedia.description, copied)
    assertEquals("Description copiée dans le presse-papier.", lastMessage)

    composeRule.onNodeWithTag("open_original_browser_button").performClick()
    assertEquals(sampleMedia.originalUrl, openedBrowserUrl)
  }
}
