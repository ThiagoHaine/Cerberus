package app.gamenative.catalogue

import java.text.Normalizer

internal object CatalogueText {
    /**
     * Lowercase, strip accents/marks, replace every non-alphanumeric run with a single space.
     * Keeps titleFold / searchName free of ™ ® © commas and similar noise so SQL instr and
     * token matching stay aligned with download-source titles.
     */
    fun fold(value: String): String {
        val decomposed = Normalizer.normalize(value, Normalizer.Form.NFD)
        val withoutMarks = decomposed.replace(MARKS, "")
        return withoutMarks.lowercase().replace(NON_ALNUM, " ").trim().replace(SPACES, " ")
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
        return indexOfTokens(haystackTokens, needleTokens) != null
    }

    /**
     * Game-to-source title match after [fold].
     * Short titles still need the full token phrase. Titles with more than three words also
     * match when any contiguous run of at least three needle tokens appears in order, unless
     * the tokens right after that run look like conflicting sequel/version markers (GTA V vs VI).
     */
    fun matchesGameTitle(haystack: String, needle: String): Boolean {
        if (needle.isBlank()) return false
        val needleTokens = tokens(needle)
        if (needleTokens.isEmpty()) return false
        val haystackTokens = tokens(haystack)
        if (containsFoldedPhrase(haystack, needle)) return true
        if (needleTokens.size <= LONG_TITLE_MIN_TOKENS) return false
        for (window in needleTokens.size downTo LONG_TITLE_MIN_TOKENS) {
            for (start in 0..(needleTokens.size - window)) {
                val slice = needleTokens.subList(start, start + window)
                val at = indexOfTokens(haystackTokens, slice) ?: continue
                if (!sequelConflict(needleTokens, start, window, haystackTokens, at)) return true
            }
        }
        return false
    }

    /** Cheap SQL prefilter key: full folded title, or the first three tokens for long names. */
    fun matchProbe(folded: String): String {
        val parts = tokens(folded)
        if (parts.isEmpty()) return ""
        if (parts.size <= LONG_TITLE_MIN_TOKENS) return parts.joinToString(" ")
        return parts.take(LONG_TITLE_MIN_TOKENS).joinToString(" ")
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

    private fun indexOfTokens(haystack: List<String>, needle: List<String>): Int? {
        if (needle.isEmpty() || needle.size > haystack.size) return null
        outer@ for (start in 0..(haystack.size - needle.size)) {
            for (offset in needle.indices) {
                if (haystack[start + offset] != needle[offset]) continue@outer
            }
            return start
        }
        return null
    }

    private fun sequelConflict(
        needle: List<String>,
        needleStart: Int,
        window: Int,
        haystack: List<String>,
        haystackStart: Int,
    ): Boolean {
        val needleNext = needle.getOrNull(needleStart + window)
        val haystackNext = haystack.getOrNull(haystackStart + window)
        return needleNext != null &&
            haystackNext != null &&
            isVersionToken(needleNext) &&
            isVersionToken(haystackNext) &&
            needleNext != haystackNext
    }

    private fun isVersionToken(token: String): Boolean {
        if (VERSION_ROMAN.matches(token)) return true
        if (token.length <= 3 && token.all { it.isDigit() }) return true
        return VERSION_PREFIX.matches(token)
    }

    private const val LONG_TITLE_MIN_TOKENS = 3
    private val MARKS = Regex("\\p{Mn}+")
    private val NON_ALNUM = Regex("[^a-z0-9]+")
    private val SPACES = Regex(" +")
    private val VERSION_ROMAN = Regex("^(?=[ivxlcdm]+$)m{0,3}(cm|cd|d?c{0,3})(xc|xl|l?x{0,3})(ix|iv|v?i{0,3})$")
    private val VERSION_PREFIX = Regex("^v\\d+$")
}
