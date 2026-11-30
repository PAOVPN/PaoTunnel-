package com.example.vpn.model

import java.util.Locale

object CountryFlagHelper {

  private const val REGIONAL_INDICATOR_START = 0x1F1E6
  private const val REGIONAL_INDICATOR_END = 0x1F1FF

  private val COUNTRY_NAME_TO_ISO: List<Pair<String, String>> =
    listOf(
      "united states" to "US",
      "united kingdom" to "GB",
      "south korea" to "KR",
      "hong kong" to "HK",
      "saudi arabia" to "SA",
      "new zealand" to "NZ",
      "south africa" to "ZA",
      "sri lanka" to "LK",
      "viet nam" to "VN",
      "thailand" to "TH",
      "singapore" to "SG",
      "myanmar" to "MM",
      "burma" to "MM",
      "japan" to "JP",
      "korea" to "KR",
      "taiwan" to "TW",
      "vietnam" to "VN",
      "malaysia" to "MY",
      "indonesia" to "ID",
      "philippines" to "PH",
      "cambodia" to "KH",
      "laos" to "LA",
      "india" to "IN",
      "bangladesh" to "BD",
      "pakistan" to "PK",
      "nepal" to "NP",
      "china" to "CN",
      "germany" to "DE",
      "france" to "FR",
      "netherlands" to "NL",
      "holland" to "NL",
      "britain" to "GB",
      "england" to "GB",
      "canada" to "CA",
      "australia" to "AU",
      "russia" to "RU",
      "turkey" to "TR",
      "turkiye" to "TR",
      "brazil" to "BR",
      "finland" to "FI",
      "sweden" to "SE",
      "norway" to "NO",
      "denmark" to "DK",
      "switzerland" to "CH",
      "italy" to "IT",
      "spain" to "ES",
      "poland" to "PL",
      "ireland" to "IE",
      "austria" to "AT",
      "belgium" to "BE",
      "portugal" to "PT",
      "ukraine" to "UA",
      "dubai" to "AE",
      "uae" to "AE",
      "usa" to "US",
    )

  // Uppercase 2-letter codes safe to match inside server names without colliding with common words like "My" or "In"
  private val SAFE_NAME_ISO_CODES: Set<String> =
    setOf(
      "TH", "SG", "US", "JP", "MM", "KR", "HK", "TW", "DE", "FR", "NL",
      "GB", "UK", "CA", "AU", "VN", "ID", "PH", "KH", "LA", "BD", "AE",
      "RU", "TR", "BR", "FI", "SE", "NO", "CH", "PL", "CN", "NZ",
    )

  fun resolveFlagEmoji(countryHint: String, serverName: String = ""): String? {
    resolveFromText(countryHint, allowAnyTwoLetterIso = true)?.let { return it }
    resolveFromText(serverName, allowAnyTwoLetterIso = false)?.let { return it }
    return null
  }

  private fun resolveFromText(raw: String, allowAnyTwoLetterIso: Boolean): String? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return null

    // 1. Existing Unicode flag emoji (e.g., "🇹🇭", "Thailand 🇹🇭")
    extractFirstFlagEmoji(trimmed)?.let { return it }

    // 2. Exact 2-letter ISO code in countryHint (e.g., "TH", "sg", "uk")
    if (allowAnyTwoLetterIso) {
      isoCodeToFlagEmoji(trimmed)?.let { return it }
    }

    // 3. Country name match (case-insensitive word boundaries)
    val lower = trimmed.lowercase(Locale.US)
    for ((name, iso) in COUNTRY_NAME_TO_ISO) {
      val regex = Regex("""(?<![a-z])${Regex.escape(name)}(?![a-z])""")
      if (regex.containsMatchIn(lower)) {
        return isoCodeToFlagEmoji(iso)
      }
    }

    // 4. Tokenized ISO codes (e.g., "TH-01", "[SG] Fast", "US | VLESS", "DE1")
    val tokens =
      trimmed.split(Regex("""[^A-Za-z]+""")).filter { it.length == 2 }
    for (token in tokens) {
      val normalized = token.uppercase(Locale.US)
      if (allowAnyTwoLetterIso) {
        isoCodeToFlagEmoji(normalized)?.let { return it }
      } else if (token == normalized && normalized in SAFE_NAME_ISO_CODES) {
        isoCodeToFlagEmoji(normalized)?.let { return it }
      }
    }

    return null
  }

  fun isoCodeToFlagEmoji(iso2: String): String? {
    val normalized = iso2.trim().uppercase(Locale.US).let { if (it == "UK") "GB" else it }
    if (normalized.length != 2) return null
    val c0 = normalized[0]
    val c1 = normalized[1]
    if (c0 !in 'A'..'Z' || c1 !in 'A'..'Z') return null
    val first = REGIONAL_INDICATOR_START + (c0 - 'A')
    val second = REGIONAL_INDICATOR_START + (c1 - 'A')
    return String(intArrayOf(first, second), 0, 2)
  }

  private fun extractFirstFlagEmoji(text: String): String? {
    var i = 0
    while (i < text.length) {
      val cp1 = text.codePointAt(i)
      val len1 = Character.charCount(cp1)
      if (cp1 in REGIONAL_INDICATOR_START..REGIONAL_INDICATOR_END && i + len1 < text.length) {
        val cp2 = text.codePointAt(i + len1)
        if (cp2 in REGIONAL_INDICATOR_START..REGIONAL_INDICATOR_END) {
          val len2 = Character.charCount(cp2)
          return text.substring(i, i + len1 + len2)
        }
      }
      i += len1
    }
    return null
  }
}
