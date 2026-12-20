package com.example.data.extractor

import org.json.JSONArray
import org.json.JSONObject

data class ParsedHtmlMetadata(
  val title: String? = null,
  val description: String? = null,
  val author: String? = null,
  val publishedAt: String? = null,
  val canonicalUrl: String? = null,
  val ogVideoUrls: List<String> = emptyList(),
  val ogImageUrls: List<String> = emptyList(),
  val html5VideoUrls: List<String> = emptyList(),
  val jsonLdVideoUrls: List<String> = emptyList(),
  val jsonLdImageUrls: List<String> = emptyList(),
)

object HtmlMetadataParser {
  private val titleRegex =
    Regex("""<title[^>]*>(.*?)</title>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
  private val metaTagRegex = Regex("""<meta\s+[^>]*>""", RegexOption.IGNORE_CASE)
  private val linkCanonicalRegex =
    Regex("""<link\s+[^>]*rel=["']canonical["'][^>]*>""", RegexOption.IGNORE_CASE)
  private val linkImageSrcRegex =
    Regex("""<link\s+[^>]*rel=["']image_src["'][^>]*>""", RegexOption.IGNORE_CASE)
  private val timeDatetimeRegex =
    Regex("""<time[^>]+datetime\s*=\s*(?:"([^"]+)"|'([^']+)')[^>]*>""", RegexOption.IGNORE_CASE)
  private val attrRegex = Regex("""([a-zA-Z0-9_:-]+)\s*=\s*(?:"([^"]*)"|'([^']*)')""")
  private val ldJsonRegex =
    Regex(
      """<script[^>]*type=["']application/ld\+json["'][^>]*>(.*?)</script>""",
      setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
    )
  private val videoSrcRegex =
    Regex("""<(?:video|source)[^>]+src\s*=\s*(?:"([^"]+)"|'([^']+)')[^>]*>""", RegexOption.IGNORE_CASE)

  fun parse(html: String): ParsedHtmlMetadata {
    val ogVideos = linkedSetOf<String>()
    val ogImages = linkedSetOf<String>()
    val html5Videos = linkedSetOf<String>()
    val jsonLdVideos = linkedSetOf<String>()
    val jsonLdImages = linkedSetOf<String>()

    var ogTitle: String? = null
    var twitterTitle: String? = null
    var metaTitle: String? = null
    val descriptionCandidates = mutableListOf<String>()
    var author: String? = null
    var publishedAtRaw: String? = null
    var canonicalUrl: String? = null

    for (match in metaTagRegex.findAll(html)) {
      val attrs = parseAttributes(match.value)
      val key = (attrs["property"] ?: attrs["name"] ?: attrs["itemprop"] ?: "").lowercase()
      val rawContent = attrs["content"].orEmpty().trim()
      if (rawContent.isEmpty()) continue

      when (key) {
        "og:title" -> if (ogTitle == null) ogTitle = rawContent
        "twitter:title" -> if (twitterTitle == null) twitterTitle = rawContent
        "title" -> if (metaTitle == null) metaTitle = rawContent
        "og:description", "twitter:description", "description" -> {
          MetadataSanitizer.cleanDescription(rawContent)?.let { descriptionCandidates.add(it) }
        }
        "author", "article:author", "twitter:creator", "parsely-author" -> {
          if (author == null) author = rawContent
        }
        "article:published_time",
        "og:published_time",
        "datepublished",
        "publishdate",
        "uploaddate",
        "pubdate",
        "date",
        "parsely-pub-date" -> {
          if (publishedAtRaw == null) publishedAtRaw = rawContent
        }
        "og:url" -> {
          val decodedUrl = MetadataSanitizer.cleanText(rawContent)
          if (canonicalUrl == null && decodedUrl != null && decodedUrl.startsWith("http")) {
            canonicalUrl = decodedUrl
          }
        }
        "og:video",
        "og:video:url",
        "og:video:secure_url",
        "twitter:player:stream" -> {
          val decoded = decodeHtmlEntities(rawContent)
          if (isValidMediaCandidate(decoded)) ogVideos.add(decoded)
        }
        "og:image",
        "og:image:url",
        "og:image:secure_url",
        "twitter:image",
        "twitter:image:src" -> {
          val decoded = decodeHtmlEntities(rawContent)
          if (isValidMediaCandidate(decoded)) ogImages.add(decoded)
        }
      }
    }

    linkCanonicalRegex.find(html)?.let { match ->
      val href = parseAttributes(match.value)["href"]?.let(::decodeHtmlEntities)?.trim()
      if (!href.isNullOrBlank() && href.startsWith("http")) {
        canonicalUrl = href
      }
    }

    linkImageSrcRegex.find(html)?.let { match ->
      val href = parseAttributes(match.value)["href"]?.let(::decodeHtmlEntities)?.trim()
      if (!href.isNullOrBlank() && isValidMediaCandidate(href)) {
        ogImages.add(href)
      }
    }

    if (publishedAtRaw == null) {
      timeDatetimeRegex.find(html)?.let { match ->
        val dt = (match.groupValues[1].ifEmpty { match.groupValues[2] }).trim()
        if (dt.isNotBlank()) publishedAtRaw = dt
      }
    }

    for (match in videoSrcRegex.findAll(html)) {
      val src = decodeHtmlEntities((match.groupValues[1].ifEmpty { match.groupValues[2] }).trim())
      if (isValidMediaCandidate(src)) {
        html5Videos.add(src)
      }
    }

    for (match in ldJsonRegex.findAll(html)) {
      val rawJson = match.groupValues[1].trim()
      if (rawJson.isEmpty()) continue
      parseJsonLdBlock(rawJson, jsonLdVideos, jsonLdImages)?.let { ld ->
        if (ogTitle == null && !ld.title.isNullOrBlank()) ogTitle = ld.title
        if (!ld.description.isNullOrBlank()) {
          MetadataSanitizer.cleanDescription(ld.description)?.let { descriptionCandidates.add(it) }
        }
        if (author == null && !ld.author.isNullOrBlank()) author = ld.author
        if (publishedAtRaw == null && !ld.publishedAt.isNullOrBlank()) {
          publishedAtRaw = ld.publishedAt
        }
      }
    }

    val htmlTitle = titleRegex.find(html)?.groupValues?.getOrNull(1)?.trim()

    val cleanTitle =
      MetadataSanitizer.cleanTitle(ogTitle ?: twitterTitle ?: metaTitle ?: htmlTitle)
    val bestDescription =
      descriptionCandidates
        .distinct()
        .maxByOrNull { it.length }
    val cleanAuthor = MetadataSanitizer.cleanText(author)
    val cleanPublishedAt = MetadataSanitizer.cleanPublishedDate(publishedAtRaw)

    return ParsedHtmlMetadata(
      title = cleanTitle,
      description = bestDescription,
      author = cleanAuthor,
      publishedAt = cleanPublishedAt,
      canonicalUrl = canonicalUrl,
      ogVideoUrls = ogVideos.toList(),
      ogImageUrls = ogImages.toList(),
      html5VideoUrls = html5Videos.toList(),
      jsonLdVideoUrls = jsonLdVideos.toList(),
      jsonLdImageUrls = jsonLdImages.toList(),
    )
  }

  private fun parseAttributes(tag: String): Map<String, String> {
    val map = mutableMapOf<String, String>()
    for (m in attrRegex.findAll(tag)) {
      val key = m.groupValues[1].lowercase()
      val value = m.groupValues[2].ifEmpty { m.groupValues[3] }
      map[key] = value
    }
    return map
  }

  private data class JsonLdMeta(
    val title: String? = null,
    val description: String? = null,
    val author: String? = null,
    val publishedAt: String? = null,
  )

  private fun parseJsonLdBlock(
    rawJson: String,
    videosOut: MutableSet<String>,
    imagesOut: MutableSet<String>,
  ): JsonLdMeta? {
    return runCatching {
      var title: String? = null
      var description: String? = null
      var author: String? = null
      var publishedAt: String? = null

      fun inspectObject(obj: JSONObject) {
        if (title == null) {
          title =
            obj.optString("name").takeIf { it.isNotBlank() }
              ?: obj.optString("headline").takeIf { it.isNotBlank() }
        }
        if (description == null) {
          description =
            obj.optString("description").takeIf { it.isNotBlank() }
              ?: obj.optString("articleBody").takeIf { it.isNotBlank() }
        }
        if (publishedAt == null) {
          publishedAt =
            obj.optString("uploadDate").takeIf { it.isNotBlank() }
              ?: obj.optString("datePublished").takeIf { it.isNotBlank() }
              ?: obj.optString("dateCreated").takeIf { it.isNotBlank() }
        }
        if (author == null) {
          val authorObj: Any? = obj.opt("author") ?: obj.opt("creator")
          author =
            when (authorObj) {
              is JSONObject -> authorObj.optString("name").takeIf { it.isNotBlank() }
              is JSONArray ->
                (authorObj.opt(0) as? JSONObject)?.optString("name")?.takeIf { it.isNotBlank() }
                  ?: authorObj.optString(0).takeIf { it.isNotBlank() }
              is String -> authorObj.takeIf { it.isNotBlank() }
              else -> null
            }
        }
        val contentUrl = obj.optString("contentUrl")
        if (contentUrl.isNotBlank()) {
          val cleanedUrl = unescapeJsonUrl(contentUrl)
          if (isValidMediaCandidate(cleanedUrl)) videosOut.add(cleanedUrl)
        }
        val thumb: Any? = obj.opt("thumbnailUrl")
        if (thumb is String) {
          val cleanedThumb = unescapeJsonUrl(thumb)
          if (isValidMediaCandidate(cleanedThumb)) imagesOut.add(cleanedThumb)
        } else if (thumb is JSONArray) {
          for (i in 0 until thumb.length()) {
            val item = unescapeJsonUrl(thumb.optString(i))
            if (item.isNotBlank() && isValidMediaCandidate(item)) {
              imagesOut.add(item)
            }
          }
        }
        val imageField: Any? = obj.opt("image")
        if (imageField is String) {
          val cleanedImg = unescapeJsonUrl(imageField)
          if (isValidMediaCandidate(cleanedImg)) imagesOut.add(cleanedImg)
        } else if (imageField is JSONObject) {
          val u = unescapeJsonUrl(imageField.optString("url"))
          if (u.isNotBlank() && isValidMediaCandidate(u)) imagesOut.add(u)
        }
        val videoField = obj.optJSONObject("video")
        if (videoField != null) inspectObject(videoField)
        val graph = obj.optJSONArray("@graph")
        if (graph != null) {
          for (i in 0 until graph.length()) {
            graph.optJSONObject(i)?.let(::inspectObject)
          }
        }
      }

      if (rawJson.startsWith("[")) {
        val arr = JSONArray(rawJson)
        for (i in 0 until arr.length()) {
          arr.optJSONObject(i)?.let(::inspectObject)
        }
      } else {
        inspectObject(JSONObject(rawJson))
      }
      JsonLdMeta(
        title = title,
        description = description,
        author = author,
        publishedAt = publishedAt,
      )
    }.getOrNull()
  }

  fun unescapeJsonUrl(raw: String): String {
    return raw
      .replace("\\/", "/")
      .replace("\\u0026", "&")
      .replace("\\u003d", "=")
      .replace("\\u003D", "=")
      .replace("\\u002F", "/")
      .replace("\\u002f", "/")
      .replace("&amp;", "&")
  }

  fun decodeHtmlEntities(input: String): String {
    return MetadataSanitizer.cleanText(input, multiline = true) ?: input
  }

  fun isValidMediaCandidate(url: String): Boolean {
    if (!url.startsWith("http://") && !url.startsWith("https://")) return false
    if (UrlClassifier.isLikelyAdOrTrackerUrl(url)) return false
    return true
  }
}
