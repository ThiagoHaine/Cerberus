package app.gamenative.catalogue

import java.text.Normalizer

internal object CatalogueText {
    /**
     * Lowercase, strip accents/marks, drop quotes/apostrophes (so don't≡dont), replace every
     * other non-alphanumeric run with a space, then glue lone letters onto the previous token
     * (don t ≡ dont) unless that letter is a sequel/version marker (GTA V).
     */
    fun fold(value: String): String {
        val decomposed = Normalizer.normalize(value, Normalizer.Form.NFD)
        val withoutMarks = decomposed.replace(MARKS, "")
        val withoutQuotes = withoutMarks.lowercase().replace(QUOTES, "")
        val spaced = withoutQuotes.replace(NON_ALNUM, " ").trim().replace(SPACES, " ")
        return compactContractionTokens(spaced)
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
     * Game-to-source title match. Both sides go through [fold] so source titles and Steam
     * names share the same rules (don't≡dont≡don t, ™ stripped, etc.).
     * Short titles still need the full token phrase. Titles with more than three words also
     * match when any contiguous run of at least three needle tokens appears in order, unless
     * the tokens right after that run look like conflicting sequel/version markers (GTA V vs VI).
     */
    fun matchesGameTitle(sourceTitle: String, gameTitle: String): Boolean {
        val haystack = fold(sourceTitle)
        val needle = fold(gameTitle)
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

    /**
     * SQL prefilter key: spaced fold with spaces removed ("dontstarve").
     * Used when a title has no token of length >= 3.
     */
    fun matchCompact(folded: String): String = folded.replace(" ", "")

    /**
     * Tokens the source prefilter must each find. Long titles contribute the first three,
     * looked up separately so a colon or dash stored in an old lower(title) row
     * ("Skul: The Hero Slayer") does not have to disappear between them.
     * Tokens shorter than three characters are omitted when a longer one remains,
     * so a leading "a" does not match every title.
     */
    fun sqlTokens(folded: String): List<String> {
        val parts = tokens(folded)
        if (parts.isEmpty()) return emptyList()
        val window = if (parts.size > LONG_TITLE_MIN_TOKENS) {
            parts.take(LONG_TITLE_MIN_TOKENS)
        } else {
            parts
        }
        val significant = window.filter { it.length >= 3 }
        if (significant.isNotEmpty()) return significant
        val compact = matchCompact(window.joinToString(" "))
        return if (compact.length >= 3) listOf(compact) else emptyList()
    }

    /**
     * Glued probe for long titles (first three tokens), otherwise [matchCompact].
     */
    fun matchProbe(folded: String): String {
        val parts = tokens(folded)
        if (parts.isEmpty()) return ""
        if (parts.size > LONG_TITLE_MIN_TOKENS) {
            return matchCompact(parts.take(LONG_TITLE_MIN_TOKENS).joinToString(" "))
        }
        return matchCompact(folded)
    }

    fun tokens(folded: String): List<String> =
        folded.split(NON_ALNUM).filter { it.isNotEmpty() }

    /** Join "don"+"t" → "dont"; leave version letters like "v" alone. */
    private fun compactContractionTokens(spaced: String): String {
        val parts = spaced.split(NON_ALNUM).filter { it.isNotEmpty() }
        if (parts.isEmpty()) return ""
        val out = ArrayList<String>(parts.size)
        for (part in parts) {
            val previous = out.lastOrNull()
            if (
                previous != null &&
                part.length == 1 &&
                part[0].isLetter() &&
                !isVersionToken(part)
            ) {
                out[out.lastIndex] = previous + part
            } else {
                out.add(part)
            }
        }
        return out.joinToString(" ")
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
    private val QUOTES = Regex("[\\u0027\\u0060\\u00B4\\u2018\\u2019\\u201A\\u201B\\u2032\\u2035\"]+")
    private val NON_ALNUM = Regex("[^a-z0-9]+")
    private val SPACES = Regex(" +")
    private val VERSION_ROMAN = Regex("^(?=[ivxlcdm]+$)m{0,3}(cm|cd|d?c{0,3})(xc|xl|l?x{0,3})(ix|iv|v?i{0,3})$")
    private val VERSION_PREFIX = Regex("^v\\d+$")
}
