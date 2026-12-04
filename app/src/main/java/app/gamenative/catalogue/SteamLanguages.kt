package app.gamenative.catalogue

import java.util.Locale

/**
 * O parâmetro `l` da ficha pública da Steam usa nomes próprios, não o código BCP-47.
 * Idioma desconhecido cai em inglês.
 */
internal object SteamLanguages {
    fun country(locale: Locale = Locale.getDefault()): String =
        if (code(locale) == "brazilian") "BR" else "US"

    fun code(locale: Locale = Locale.getDefault()): String {
        val language = locale.language.lowercase(Locale.ROOT)
        val country = locale.country.lowercase(Locale.ROOT)
        return when {
            language == "pt" && country == "br" -> "brazilian"
            language == "pt" -> "portuguese"
            language == "zh" && (country == "tw" || country == "hk" || country == "mo") -> "tchinese"
            language == "zh" -> "schinese"
            language == "ko" -> "koreana"
            language == "es" && country == "mx" -> "latam"
            language == "es" && country != "es" && country.isNotEmpty() -> "latam"
            else -> NAMES[language] ?: "english"
        }
    }

    private val NAMES = mapOf(
        "en" to "english",
        "ar" to "arabic",
        "bg" to "bulgarian",
        "cs" to "czech",
        "da" to "danish",
        "de" to "german",
        "el" to "greek",
        "es" to "spanish",
        "fi" to "finnish",
        "fr" to "french",
        "hu" to "hungarian",
        "id" to "indonesian",
        "it" to "italian",
        "ja" to "japanese",
        "nl" to "dutch",
        "no" to "norwegian",
        "nb" to "norwegian",
        "pl" to "polish",
        "ro" to "romanian",
        "ru" to "russian",
        "sv" to "swedish",
        "th" to "thai",
        "tr" to "turkish",
        "uk" to "ukrainian",
        "vi" to "vietnamese",
    )
}
