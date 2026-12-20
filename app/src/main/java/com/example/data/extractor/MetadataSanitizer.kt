package com.example.data.extractor

import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Safely cleans extracted metadata text (HTML entities, Unicode/JS escapes, UTF-8/Latin-1
 * mojibake, and leading view/reaction counters on titles) while preserving the original text
 * whenever cleaning could corrupt or alter real content.
 */
object MetadataSanitizer {
  private val unicodeEscapeRegex = Regex("""\\u([0-9a-fA-F]{4})""")
  private val hexEscapeRegex = Regex("""\\x([0-9a-fA-F]{2})""")
  private val decimalEntityRegex = Regex("""&#(\d{1,7});""")
  private val hexEntityRegex = Regex("""&#[xX]([0-9a-fA-F]{1,6});""")

  private val namedEntities =
    mapOf(
      "amp" to "&",
      "quot" to "\"",
      "apos" to "'",
      "lt" to "<",
      "gt" to ">",
      "nbsp" to " ",
      "ndash" to "–",
      "mdash" to "—",
      "lsquo" to "‘",
      "rsquo" to "’",
      "sbquo" to "‚",
      "ldquo" to "“",
      "rdquo" to "”",
      "bdquo" to "„",
      "laquo" to "«",
      "raquo" to "»",
      "hellip" to "…",
      "bull" to "•",
      "middot" to "·",
      "copy" to "©",
      "reg" to "®",
      "trade" to "™",
      "euro" to "€",
      "eacute" to "é",
      "Eacute" to "É",
      "egrave" to "è",
      "Egrave" to "È",
      "ecirc" to "ê",
      "Ecirc" to "Ê",
      "euml" to "ë",
      "agrave" to "à",
      "Agrave" to "À",
      "acirc" to "â",
      "Acirc" to "Â",
      "ccedil" to "ç",
      "Ccedil" to "Ç",
      "icirc" to "î",
      "iuml" to "ï",
      "ocirc" to "ô",
      "ugrave" to "ù",
      "ucirc" to "û",
      "uuml" to "ü",
      "ntilde" to "ñ",
      "rsquo;" to "’",
    )

  private val namedEntityRegex = Regex("""&([a-zA-Z]{2,10});""")

  private val mojibakeMarkerRegex =
    Regex(
      """(?:Ã[\u0080-\u00BF©¨ª¢§´¹»¯«‰]|â€[™œ”–—¦˜¢]|Â[«»©®°\u00A0]|ðŸ)"""
    )

  // Windows-1252 characters between 0x80..0x9F mapped back to their raw single-byte values
  private val cp1252Extras: Map<Char, Byte> =
    mapOf(
      '€' to 0x80.toByte(),
      '‚' to 0x82.toByte(),
      'ƒ' to 0x83.toByte(),
      '„' to 0x84.toByte(),
      '…' to 0x85.toByte(),
      '†' to 0x86.toByte(),
      '‡' to 0x87.toByte(),
      'ˆ' to 0x88.toByte(),
      '‰' to 0x89.toByte(),
      'Š' to 0x8A.toByte(),
      '‹' to 0x8B.toByte(),
      'Œ' to 0x8C.toByte(),
      'Ž' to 0x8E.toByte(),
      '‘' to 0x91.toByte(),
      '’' to 0x92.toByte(),
      '“' to 0x93.toByte(),
      '”' to 0x94.toByte(),
      '•' to 0x95.toByte(),
      '–' to 0x96.toByte(),
      '—' to 0x97.toByte(),
      '˜' to 0x98.toByte(),
      '™' to 0x99.toByte(),
      'š' to 0x9A.toByte(),
      '›' to 0x9B.toByte(),
      'œ' to 0x9C.toByte(),
      'ž' to 0x9E.toByte(),
      'Ÿ' to 0x9F.toByte(),
    )

  /**
   * Matches ONLY parasitic view/reaction/engagement counters placed at the start of a title
   * (e.g. "1,2 M vues · 45 K réactions | Titre", "38K views • Clip", "12 340 j'aime - Video").
   */
  private val singleCounterSegment =
    """\d+(?:[.,\s\u00A0\u202F]\d+)*\s*(?:[kKmMbB]|Mds?|Md)?\s*(?:vues?|views?|réactions?|reactions?|likes?|j['’]aime|partages?|shares?|commentaires?|comments?|visionnages?|lectures?|plays?|followers?|abonnés?|abonnes?)"""

  private val leadingCounterPrefixRegex =
    Regex(
      pattern =
        """^\s*$singleCounterSegment(?:\s*(?:[·•|,+/;-]|\set\s|\sand\s)\s*$singleCounterSegment)*\s*(?:[·•|:\-—/]+)\s*""",
      options = setOf(RegexOption.IGNORE_CASE),
    )

  fun cleanText(raw: String?, multiline: Boolean = false): String? {
    if (raw == null) return null
    val originalTrimmed = raw.trim()
    if (originalTrimmed.isEmpty()) return null

    val cleaned =
      runCatching {
        var text = decodeEscapesAndEntities(originalTrimmed)
        text = fixMojibakeSafely(text)
        text = stripInvisibleControls(text, multiline)
        if (multiline) {
          text
            .replace("\r\n", "\n")
            .replace("\r", "\n")
            .lines()
            .joinToString("\n") { line -> line.replace(Regex("""[ \t]+"""), " ").trimEnd() }
            .replace(Regex("""\n{3,}"""), "\n\n")
            .trim()
        } else {
          text.replace(Regex("""\s+"""), " ").trim()
        }
      }.getOrNull()

    return when {
      cleaned.isNullOrBlank() -> originalTrimmed
      cleaned.contains('\uFFFD') && !originalTrimmed.contains('\uFFFD') -> originalTrimmed
      else -> cleaned
    }
  }

  fun cleanTitle(rawTitle: String?): String? {
    val cleanedBase = cleanText(rawTitle, multiline = false) ?: return null
    val match = leadingCounterPrefixRegex.find(cleanedBase) ?: return cleanedBase
    val remainder = cleanedBase.removeRange(match.range).trim()
    val hasSubstantialRemainder = remainder.count { it.isLetterOrDigit() } >= 2
    return if (hasSubstantialRemainder) remainder else cleanedBase
  }

  fun cleanDescription(rawDescription: String?): String? {
    return cleanText(rawDescription, multiline = true)
  }

  fun cleanPublishedDate(rawDate: String?): String? {
    val cleaned = cleanText(rawDate, multiline = false) ?: return null
    if (cleaned.isBlank()) return null

    // Unix epoch timestamp (10-digit seconds or 13-digit milliseconds)
    val digitsOnly = cleaned.toLongOrNull()
    if (digitsOnly != null) {
      val millis =
        when (cleaned.length) {
          10 -> digitsOnly * 1000L
          13 -> digitsOnly
          else -> null
        }
      if (millis != null && millis > 946684800_000L) {
        return formatFrenchDate(Date(millis), includeTime = true)
      }
    }

    // Standard ISO-8601 date-time or date formats
    val isoPatterns =
      listOf(
        "yyyy-MM-dd'T'HH:mm:ssXXX" to true,
        "yyyy-MM-dd'T'HH:mm:ss.SSSXXX" to true,
        "yyyy-MM-dd'T'HH:mm:ss'Z'" to true,
        "yyyy-MM-dd'T'HH:mm:ss" to true,
        "yyyy-MM-dd HH:mm:ss" to true,
        "yyyy-MM-dd" to false,
      )
    for ((pattern, hasTime) in isoPatterns) {
      val parsed =
        runCatching {
          SimpleDateFormat(pattern, Locale.US).apply {
            if (pattern.endsWith("'Z'")) timeZone = TimeZone.getTimeZone("UTC")
          }.parse(cleaned)
        }.getOrNull()
      if (parsed != null) {
        return formatFrenchDate(parsed, includeTime = hasTime)
      }
    }

    // Preserve already human-readable date string cleanly
    return cleaned
  }

  private fun formatFrenchDate(date: Date, includeTime: Boolean): String {
    val pattern = if (includeTime) "dd/MM/yyyy 'à' HH:mm" else "dd/MM/yyyy"
    return SimpleDateFormat(pattern, Locale.FRANCE).format(date)
  }

  private fun decodeEscapesAndEntities(input: String): String {
    var result = input
    // Decode JSON/JS escapes (\n, \r, \t, \/, \uXXXX, \xXX)
    if (result.contains('\\')) {
      result =
        result
          .replace("\\r\\n", "\n")
          .replace("\\n", "\n")
          .replace("\\r", "")
          .replace("\\t", " ")
          .replace("\\/", "/")
          .replace("\\\"", "\"")
          .replace("\\'", "'")

      result =
        unicodeEscapeRegex.replace(result) { match ->
          val code = match.groupValues[1].toIntOrNull(16)
          if (code != null) code.toChar().toString() else match.value
        }

      result =
        hexEscapeRegex.replace(result) { match ->
          val code = match.groupValues[1].toIntOrNull(16)
          if (code != null) code.toChar().toString() else match.value
        }
    }

    // Up to 2 passes of HTML entity decoding handles double-encoded entities (&amp;eacute; -> é)
    repeat(2) {
      if (!result.contains('&')) return@repeat
      val before = result
      result =
        decimalEntityRegex.replace(result) { match ->
          val cp = match.groupValues[1].toIntOrNull()
          if (cp != null && cp in 1..0x10FFFF) String(Character.toChars(cp)) else match.value
        }
      result =
        hexEntityRegex.replace(result) { match ->
          val cp = match.groupValues[1].toIntOrNull(16)
          if (cp != null && cp in 1..0x10FFFF) String(Character.toChars(cp)) else match.value
        }
      result =
        namedEntityRegex.replace(result) { match ->
          val key = match.groupValues[1]
          namedEntities[key] ?: namedEntities[key.lowercase()] ?: match.value
        }
      if (result == before) return@repeat
    }

    return result
  }

  internal fun fixMojibakeSafely(input: String): String {
    if (!mojibakeMarkerRegex.containsMatchIn(input)) return input

    val bytes = ByteArray(input.length)
    for (i in input.indices) {
      val ch = input[i]
      val b: Byte? =
        when {
          ch.code in 0x00..0xFF -> ch.code.toByte()
          cp1252Extras.containsKey(ch) -> cp1252Extras[ch]
          else -> null
        }
      // If any character cannot map cleanly back to a single Windows-1252/Latin-1 byte, abort!
      if (b == null) return input
      bytes[i] = b
    }

    val decoded =
      runCatching {
        val decoder =
          Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        val out: CharBuffer = decoder.decode(ByteBuffer.wrap(bytes))
        out.toString()
      }.getOrNull() ?: return input

    // Only accept if strict UTF-8 succeeded cleanly and reduced mojibake markers
    val beforeCount = mojibakeMarkerRegex.findAll(input).count()
    val afterCount = mojibakeMarkerRegex.findAll(decoded).count()
    return if (decoded.isNotEmpty() && !decoded.contains('\uFFFD') && afterCount < beforeCount) {
      decoded
    } else {
      input
    }
  }

  private fun stripInvisibleControls(input: String, preserveNewlines: Boolean): String {
    val sb = StringBuilder(input.length)
    for (ch in input) {
      when {
        ch == '\uFEFF' || ch == '\u200B' || ch == '\u200C' || ch == '\u200D' -> Unit
        ch == '\n' -> sb.append(if (preserveNewlines) '\n' else ' ')
        ch == '\r' -> Unit
        ch.isISOControl() && ch != '\t' -> Unit
        else -> sb.append(ch)
      }
    }
    return sb.toString()
  }
}
