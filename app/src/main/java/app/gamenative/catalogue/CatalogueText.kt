package app.gamenative.catalogue

import java.text.Normalizer

internal object CatalogueText {
    fun fold(value: String): String {
        val decomposed = Normalizer.normalize(value, Normalizer.Form.NFD)
        return decomposed.replace(MARKS, "").lowercase()
    }

    fun stripHtml(value: String): String {
        val withBreaks = value
            .replace(Regex("(?i)<br\\s*/?>"), "\n")
            .replace(Regex("(?i)</p>"), "\n")
            .replace(Regex("(?i)<li>"), "\n- ")
        val stripped = withBreaks.replace(Regex("<[^>]+>"), "")
        return stripped
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&nbsp;", " ")
            .replace(Regex("[ \\t]+"), " ")
            .replace(Regex("\\n{3,}"), "\n\n")
            .trim()
    }

    private val MARKS = Regex("\\p{Mn}+")
}
