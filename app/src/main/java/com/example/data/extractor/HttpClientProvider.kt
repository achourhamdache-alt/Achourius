package com.example.data.extractor

import android.webkit.CookieManager
import com.example.model.UserAgentMode
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request

data class HttpFetchResult(
  val finalUrl: String,
  val statusCode: Int,
  val contentType: String?,
  val contentLength: Long,
  val bodyText: String?,
  val isNetworkError: Boolean = false,
  val errorMessage: String? = null,
)

class HttpClientProvider(
  extraInterceptors: List<Interceptor> = emptyList(),
) {
  val client: OkHttpClient =
    OkHttpClient.Builder()
      .connectTimeout(15, TimeUnit.SECONDS)
      .readTimeout(30, TimeUnit.SECONDS)
      .writeTimeout(30, TimeUnit.SECONDS)
      .followRedirects(true)
      .followSslRedirects(true)
      .apply {
        extraInterceptors.forEach { addInterceptor(it) }
      }
      .build()

  fun userAgentFor(mode: UserAgentMode): String {
    return when (mode) {
      UserAgentMode.MOBILE ->
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
      UserAgentMode.DESKTOP ->
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    }
  }

  fun getAuthorizedCookies(url: String): String? {
    return runCatching { CookieManager.getInstance().getCookie(url) }
      .getOrNull()
      ?.takeIf { it.isNotBlank() }
  }

  fun fetchText(
    url: String,
    userAgentMode: UserAgentMode = UserAgentMode.MOBILE,
    cookieHeader: String? = null,
    extraHeaders: Map<String, String> = emptyMap(),
  ): HttpFetchResult {
    return try {
      val builder =
        Request.Builder()
          .url(url)
          .header("User-Agent", userAgentFor(userAgentMode))
          .header(
            "Accept",
            "text/html,application/xhtml+xml,application/xml;q=0.9,application/json;q=0.8,*/*;q=0.7",
          )
          .header("Accept-Language", "fr-FR,fr;q=0.9,en-US;q=0.8,en;q=0.7")

      if (!cookieHeader.isNullOrBlank()) {
        builder.header("Cookie", cookieHeader)
      }
      extraHeaders.forEach { (k, v) -> builder.header(k, v) }

      client.newCall(builder.build()).execute().use { response ->
        val finalUrl = response.request.url.toString()
        val contentType = response.header("Content-Type")
        val contentLength = response.header("Content-Length")?.toLongOrNull() ?: -1L
        val isTextual =
          contentType == null ||
            contentType.contains("text", ignoreCase = true) ||
            contentType.contains("json", ignoreCase = true) ||
            contentType.contains("xml", ignoreCase = true) ||
            contentType.contains("javascript", ignoreCase = true) ||
            contentType.contains("mpegurl", ignoreCase = true)

        val body =
          if (isTextual) {
            response.body?.string()?.take(2_000_000)
          } else {
            null
          }

        HttpFetchResult(
          finalUrl = finalUrl,
          statusCode = response.code,
          contentType = contentType,
          contentLength = contentLength,
          bodyText = body,
        )
      }
    } catch (e: UnknownHostException) {
      HttpFetchResult(
        finalUrl = url,
        statusCode = 0,
        contentType = null,
        contentLength = -1L,
        bodyText = null,
        isNetworkError = true,
        errorMessage = "Impossible de joindre le serveur (DNS ou connexion absente) : ${e.message}",
      )
    } catch (e: SocketTimeoutException) {
      HttpFetchResult(
        finalUrl = url,
        statusCode = 0,
        contentType = null,
        contentLength = -1L,
        bodyText = null,
        isNetworkError = true,
        errorMessage = "Délai d'attente réseau dépassé.",
      )
    } catch (e: SSLException) {
      HttpFetchResult(
        finalUrl = url,
        statusCode = 0,
        contentType = null,
        contentLength = -1L,
        bodyText = null,
        isNetworkError = true,
        errorMessage = "Erreur de connexion sécurisée TLS/SSL.",
      )
    } catch (e: IOException) {
      HttpFetchResult(
        finalUrl = url,
        statusCode = 0,
        contentType = null,
        contentLength = -1L,
        bodyText = null,
        isNetworkError = true,
        errorMessage = "Erreur réseau : ${e.localizedMessage ?: "connexion interrompue"}",
      )
    } catch (e: IllegalArgumentException) {
      HttpFetchResult(
        finalUrl = url,
        statusCode = 0,
        contentType = null,
        contentLength = -1L,
        bodyText = null,
        isNetworkError = false,
        errorMessage = "URL invalide ou mal formée.",
      )
    }
  }

  fun probeMediaHeaders(
    url: String,
    userAgentMode: UserAgentMode = UserAgentMode.MOBILE,
    cookieHeader: String? = null,
  ): HttpFetchResult {
    return try {
      val builder =
        Request.Builder()
          .url(url)
          .head()
          .header("User-Agent", userAgentFor(userAgentMode))
      if (!cookieHeader.isNullOrBlank()) {
        builder.header("Cookie", cookieHeader)
      }
      client.newCall(builder.build()).execute().use { response ->
        val finalUrl = response.request.url.toString()
        val contentType = response.header("Content-Type")
        val contentLength = response.header("Content-Length")?.toLongOrNull() ?: -1L
        HttpFetchResult(
          finalUrl = finalUrl,
          statusCode = response.code,
          contentType = contentType,
          contentLength = contentLength,
          bodyText = null,
        )
      }
    } catch (e: IOException) {
      HttpFetchResult(
        finalUrl = url,
        statusCode = 0,
        contentType = null,
        contentLength = -1L,
        bodyText = null,
        isNetworkError = true,
        errorMessage = "Erreur réseau lors de la vérification du flux : ${e.localizedMessage}",
      )
    }
  }
}
