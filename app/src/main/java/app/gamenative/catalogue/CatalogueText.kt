package app.gamenative.catalogue

import java.text.Normalizer

internal object CatalogueText {
    fun fold(value: String): String {
        val decomposed = Normalizer.normalize(value, Normalizer.Form.NFD)
        return decomposed.replace(MARKS, "").lowercase()
    }

    /**
     * True when [needle] appears inside [haystack] as a contiguous sequence of whole tokens.
     * Prevents substring false positives such as "raft" in "minecraft"/"craft" or "peak" in "peaks".
     */
    fun containsFoldedPhrase(haystack: String, needle: String): Boolean {
        if (needle.isBlank()) return false
        val needleTokens = tokens(needle)
        if (needleTokens.isEmpty()) return false
        val haystackTokens = tokens(haystack)
        if (needleTokens.size > haystackTokens.size) return false
        outer@ for (start in 0..(haystackTokens.size - needleTokens.size)) {
            for (offset in needleTokens.indices) {
                if (haystackTokens[start + offset] != needleTokens[offset]) continue@outer
            }
            return true
        }
        return false
    }

    fun tokens(folded: String): List<String> =
        folded.split(NON_ALNUM).filter { it.isNotEmpty() }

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
    private val NON_ALNUM = Regex("[^a-z0-9]+")
}
