package app.gamenative.catalogue

/**
 * A busca pública devolve apps, DLCs, trilhas, demos e ferramentas.
 * O catálogo fica só com jogos.
 */
internal object CatalogueProducts {
    private val gameTypes = setOf("app", "game")
    private val blockedFragments = listOf(
        "soundtrack",
        "original soundtrack",
        "official soundtrack",
        "artbook",
        "art book",
        "wallpaper",
        "dedicated server",
        "level editor",
        "benchmark",
    )
    private val blockedSuffixes = listOf(
        " ost",
        " dlc",
        " demo",
        " sdk",
        " tool",
        " editor",
    )

    fun acceptsStoreType(type: String?): Boolean {
        val normalized = type?.trim()?.lowercase().orEmpty()
        return normalized.isEmpty() || normalized in gameTypes
    }

    fun acceptsTitle(name: String): Boolean {
        val folded = CatalogueText.fold(name)
        if (folded.isBlank()) return false
        if (blockedFragments.any { folded.contains(it) }) return false
        if (blockedSuffixes.any { folded.endsWith(it) }) return false
        if (Regex("""\bdlc\b""").containsMatchIn(folded)) return false
        return true
    }
}
