package com.example

import com.example.data.extractor.ExtractionCoordinator
import com.example.data.extractor.ExtractionRequest
import com.example.data.extractor.HttpClientProvider
import com.example.model.ExtractionResult
import com.example.model.PlatformType
import java.io.IOException
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ModularExtractorsTest {

  private fun coordinatorWithRoutes(
    handler: (Request) -> Response,
  ): ExtractionCoordinator {
    val interceptor = Interceptor { chain -> handler(chain.request()) }
    return ExtractionCoordinator(HttpClientProvider(extraInterceptors = listOf(interceptor)))
  }

  private fun textResponse(
    request: Request,
    code: Int = 200,
    contentType: String = "text/html; charset=utf-8",
    body: String = "",
    finalUrl: String? = null,
    contentLength: Long? = null,
  ): Response {
    val effectiveReq =
      if (finalUrl != null) request.newBuilder().url(finalUrl).build() else request
    val builder =
      Response.Builder()
        .request(effectiveReq)
        .protocol(Protocol.HTTP_1_1)
        .code(code)
        .message("HTTP $code")
        .body(body.toResponseBody(contentType.toMediaType()))
        .header("Content-Type", contentType)
    if (contentLength != null) {
      builder.header("Content-Length", contentLength.toString())
    }
    return builder.build()
  }

  @Test
  fun `youtube filters ads ranks progressive HD first and checks requested videoId`() = runBlocking {
    val coordinator = coordinatorWithRoutes { req ->
      val url = req.url.toString()
      when {
        url.startsWith("https://www.youtube.com/oembed") ->
          textResponse(
            req,
            contentType = "application/json",
            body =
              """{"title":"Démo Achourius","author_name":"Achourius Lab","thumbnail_url":"https://i.ytimg.com/vi/abc123XYZ/hqdefault.jpg"}""",
          )
        url.contains("watch?v=abc123XYZ") -> {
          val playerJson =
            """
            {
              "videoDetails": {"videoId": "abc123XYZ", "lengthSeconds": "95", "author": "Achourius Lab"},
              "playabilityStatus": {"status": "OK"},
              "streamingData": {
                "formats": [
                  {"itag": 18, "url": "https://rr1.googlevideo.com/videoplayback?itag=18", "mimeType": "video/mp4; codecs=\"avc1\"", "qualityLabel": "360p", "contentLength": "4000000"},
                  {"itag": 22, "url": "https://rr1.googlevideo.com/videoplayback?itag=22", "mimeType": "video/mp4; codecs=\"avc1\"", "qualityLabel": "720p", "contentLength": "12000000"},
                  {"itag": 99, "url": "https://doubleclick.net/preroll/ad.mp4", "mimeType": "video/mp4", "qualityLabel": "1080p", "contentLength": "999999"}
                ],
                "adaptiveFormats": [
                  {"itag": 140, "url": "https://rr1.googlevideo.com/videoplayback?itag=140", "mimeType": "audio/mp4; codecs=\"mp4a\"", "quality": "tiny", "contentLength": "1500000"}
                ]
              }
            }
            """.trimIndent()
          textResponse(req, body = "<html><script>var ytInitialPlayerResponse = $playerJson;</script></html>")
        }
        else -> textResponse(req, code = 404)
      }
    }

    val result = coordinator.extract(ExtractionRequest("https://youtu.be/abc123XYZ?si=tracker"))
    assertTrue(result is ExtractionResult.Success)
    val media = (result as ExtractionResult.Success).media
    assertEquals(PlatformType.YOUTUBE, media.platform)
    assertEquals("https://youtu.be/abc123XYZ", media.originalUrl)
    assertEquals("Démo Achourius", media.title)
    assertEquals(3, media.variants.size)
    // Progressive 720p ranked #1, progressive 360p #2, audio #3, ad doubleclick filtered out
    assertEquals("720p", media.variants[0].quality)
    assertEquals("360p", media.variants[1].quality)
    assertTrue(media.variants[2].isAudioOnly)
    assertFalse(media.variants.any { it.url.contains("doubleclick") })
  }

  @Test
  fun `youtube rejects wrong or suggested videoId and preserves original link`() = runBlocking {
    val coordinator = coordinatorWithRoutes { req ->
      val url = req.url.toString()
      if (url.startsWith("https://www.youtube.com/oembed")) {
        textResponse(req, code = 404)
      } else {
        val wrongJson =
          """{"videoDetails":{"videoId":"SUGGESTED_OTHER"},"playabilityStatus":{"status":"OK"},"streamingData":{"formats":[]}}"""
        textResponse(req, body = "<html><script>var ytInitialPlayerResponse = $wrongJson;</script></html>")
      }
    }

    val result = coordinator.extract(ExtractionRequest("https://www.youtube.com/watch?v=REQUESTED_1"))
    assertTrue(result is ExtractionResult.TechnicalError)
    val error = result as ExtractionResult.TechnicalError
    assertEquals("https://www.youtube.com/watch?v=REQUESTED_1", error.originalUrl)
    assertTrue(error.detail.contains("REQUESTED_1"))
  }

  @Test
  fun `youtube respects DRM and returns DrmProtected with original link`() = runBlocking {
    val coordinator = coordinatorWithRoutes { req ->
      val url = req.url.toString()
      if (url.startsWith("https://www.youtube.com/oembed")) {
        textResponse(req, contentType = "application/json", body = """{"title":"Film DRM"}""")
      } else {
        val drmJson =
          """
          {
            "videoDetails": {"videoId": "drmVid99"},
            "playabilityStatus": {"status": "OK"},
            "streamingData": {
              "formats": [
                {"itag": 18, "drmFamilies": ["WIDEVINE"], "url": "https://rr1.googlevideo.com/drm", "mimeType": "video/mp4"}
              ]
            }
          }
          """.trimIndent()
        textResponse(req, body = "<html><script>var ytInitialPlayerResponse = $drmJson;</script></html>")
      }
    }

    val result = coordinator.extract(ExtractionRequest("https://www.youtube.com/watch?v=drmVid99"))
    assertTrue(result is ExtractionResult.DrmProtected)
    assertEquals("https://www.youtube.com/watch?v=drmVid99", (result as ExtractionResult.DrmProtected).originalUrl)
  }

  @Test
  fun `short link redirect resolves before routing to Instagram and filters avatar`() = runBlocking {
    val coordinator = coordinatorWithRoutes { req ->
      val url = req.url.toString()
      when {
        url == "https://bit.ly/demo-reel" && req.method == "HEAD" ->
          textResponse(req, code = 405)
        url == "https://bit.ly/demo-reel" ->
          textResponse(
            req,
            body = """<html><head><meta http-equiv="refresh" content="0;url=https://www.instagram.com/reel/C9RealId/?igsh=xyz"></head></html>""",
          )
        url.startsWith("https://www.instagram.com/reel/C9RealId/") ->
          textResponse(
            req,
            body =
              """
              <html><head>
                <meta property="og:title" content="Reel Public IG" />
                <meta property="og:video" content="https://cdninstagram.com/v/reel_main.mp4" />
                <meta property="og:image" content="https://cdninstagram.com/s150x150/avatar.jpg" />
              </head></html>
              """.trimIndent(),
          )
        else -> textResponse(req, code = 404)
      }
    }

    val result = coordinator.extract(ExtractionRequest("https://bit.ly/demo-reel"))
    assertTrue(result is ExtractionResult.Success)
    val media = (result as ExtractionResult.Success).media
    assertEquals("https://bit.ly/demo-reel", media.originalUrl)
    assertEquals(PlatformType.INSTAGRAM, media.platform)
    assertEquals(listOf("https://cdninstagram.com/v/reel_main.mp4"), media.variants.map { it.url })
  }

  @Test
  fun `x twitter resolves tco redirect fetches oembed and ranks higher mp4 resolution`() = runBlocking {
    val coordinator = coordinatorWithRoutes { req ->
      val url = req.url.toString()
      when {
        url == "https://t.co/xyz123" ->
          textResponse(req, finalUrl = "https://x.com/achourius/status/777888")
        url.startsWith("https://publish.twitter.com/oembed") ->
          textResponse(req, contentType = "application/json", body = """{"author_name":"@achourius"}""")
        url == "https://x.com/achourius/status/777888" ->
          textResponse(
            req,
            body =
              """
              <html><head><meta property="og:title" content="Post Vidéo X" /></head>
              <body>
                <script>
                  var s1 = "https://video.twimg.com/ext_tw_video/1/pu/vid/avc1/480x270/low.mp4";
                  var s2 = "https://video.twimg.com/ext_tw_video/1/pu/vid/avc1/1280x720/hd.mp4";
                  var ad = "https://video.twimg.com/promoted/ad_break/promo.mp4";
                </script>
              </body></html>
              """.trimIndent(),
          )
        else -> textResponse(req, code = 404)
      }
    }

    val result = coordinator.extract(ExtractionRequest("https://t.co/xyz123"))
    assertTrue(result is ExtractionResult.Success)
    val media = (result as ExtractionResult.Success).media
    assertEquals("https://t.co/xyz123", media.originalUrl)
    assertEquals(PlatformType.X_TWITTER, media.platform)
    assertEquals("@achourius", media.author)
    assertEquals(2, media.variants.size)
    assertEquals("720p", media.variants[0].quality)
    assertEquals("https://video.twimg.com/ext_tw_video/1/pu/vid/avc1/1280x720/hd.mp4", media.variants[0].url)
  }

  @Test
  fun `facebook scopes to requested videoId and detects login wall cleanly`() = runBlocking {
    val coordinator = coordinatorWithRoutes { req ->
      val url = req.url.toString()
      when {
        url.contains("watch/?v=998877") ->
          textResponse(
            req,
            body =
              """
              <html><head><meta property="og:title" content="Clip Facebook"/></head>
              <body>
                <script>
                  var other = {"id":"111111","browser_native_hd_url":"https:\/\/fbcdn.net\/suggested_video\/wrong.mp4"};
                  var target = {"id":"998877","browser_native_sd_url":"https:\/\/fbcdn.net\/sd.mp4","browser_native_hd_url":"https:\/\/fbcdn.net\/hd.mp4"};
                </script>
              </body></html>
              """.trimIndent(),
          )
        url.contains("private_post") ->
          textResponse(req, finalUrl = "https://www.facebook.com/login/?next=private_post", body = "You must log in")
        else -> textResponse(req, code = 404)
      }
    }

    val ok = coordinator.extract(ExtractionRequest("https://www.facebook.com/watch/?v=998877"))
    assertTrue(ok is ExtractionResult.Success)
    val media = (ok as ExtractionResult.Success).media
    assertEquals("https://fbcdn.net/hd.mp4", media.variants.first().url)

    val auth = coordinator.extract(ExtractionRequest("https://www.facebook.com/user/videos/private_post"))
    assertTrue(auth is ExtractionResult.RequiresAuthorization)
    assertEquals(
      "https://www.facebook.com/user/videos/private_post",
      (auth as ExtractionResult.RequiresAuthorization).originalUrl,
    )
  }

  @Test
  fun `pinterest extracts video and original image while threads excludes rsrc`() = runBlocking {
    val coordinator = coordinatorWithRoutes { req ->
      val url = req.url.toString()
      when {
        url.startsWith("https://pin.it/abc") ->
          textResponse(req, finalUrl = "https://www.pinterest.com/pin/555444/")
        url == "https://www.pinterest.com/pin/555444/" ->
          textResponse(
            req,
            body =
              """
              <html><head><meta property="og:title" content="Épingle Démo"/></head>
              <body>
                <script>
                  var v = "https://v1.pinimg.com/videos/mc/720p/pin_clip.mp4";
                  var i = "https://i.pinimg.com/originals/aa/bb/pin_full.jpg";
                </script>
              </body></html>
              """.trimIndent(),
          )
        url.contains("threads.net/@user/post/TH1") ->
          textResponse(
            req,
            body =
              """
              <html><head>
                <meta property="og:title" content="Post Threads"/>
                <meta property="og:image" content="https://static.cdninstagram.com/rsrc.php/icon.png"/>
                <meta property="og:video" content="https://cdn.threads.net/v/thread_clip.mp4"/>
              </head></html>
              """.trimIndent(),
          )
        else -> textResponse(req, code = 404)
      }
    }

    val pinResult = coordinator.extract(ExtractionRequest("https://pin.it/abc"))
    assertTrue(pinResult is ExtractionResult.Success)
    val pinMedia = (pinResult as ExtractionResult.Success).media
    assertEquals("https://pin.it/abc", pinMedia.originalUrl)
    assertEquals(PlatformType.PINTEREST, pinMedia.platform)
    assertEquals(2, pinMedia.variants.size)
    assertEquals("https://v1.pinimg.com/videos/mc/720p/pin_clip.mp4", pinMedia.variants[0].url)

    val thResult = coordinator.extract(ExtractionRequest("https://www.threads.net/@user/post/TH1"))
    assertTrue(thResult is ExtractionResult.Success)
    assertEquals(
      listOf("https://cdn.threads.net/v/thread_clip.mp4"),
      (thResult as ExtractionResult.Success).media.variants.map { it.url },
    )
  }

  @Test
  fun `direct HLS encrypted manifest triggers DrmProtected and network errors preserve originalUrl`() = runBlocking {
    val drmCoordinator = coordinatorWithRoutes { req ->
      val url = req.url.toString()
      if (url.endsWith(".m3u8")) {
        textResponse(
          req,
          contentType = "application/vnd.apple.mpegurl",
          body = "#EXTM3U\n#EXT-X-KEY:METHOD=SAMPLE-AES,URI=\"skd://fairplay\"",
        )
      } else {
        throw IOException("Network down")
      }
    }

    val drmRes = drmCoordinator.extract(ExtractionRequest("https://stream.example.com/live/master.m3u8"))
    assertTrue(drmRes is ExtractionResult.DrmProtected)
    assertEquals(
      "https://stream.example.com/live/master.m3u8",
      (drmRes as ExtractionResult.DrmProtected).originalUrl,
    )

    val netRes = drmCoordinator.extract(ExtractionRequest("https://example.org/video/123"))
    assertTrue(netRes is ExtractionResult.NetworkError)
    assertEquals("https://example.org/video/123", (netRes as ExtractionResult.NetworkError).originalUrl)
  }
}
