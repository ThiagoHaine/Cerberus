package app.gamenative.download

data class ExecutableCandidate(
    val relativePath: String,
    val score: Int,
    val reasons: List<String>,
)

/**
 * Ordena executáveis sem abri-los. Metadado oficial, quando existe, vence a heurística.
 * Um acerto não significa que o runtime tenha as dependências do jogo.
 */
object GameExecutableResolver {
    fun rank(gameName: String, relativePaths: List<String>, officialPath: String? = null): List<ExecutableCandidate> {
        val official = officialPath?.replace('\\', '/')?.trim()?.trimStart('/')
        return relativePaths
            .filter { it.endsWith(".exe", ignoreCase = true) }
            .map { path -> score(gameName, path.replace('\\', '/'), official) }
            .sortedWith(compareByDescending<ExecutableCandidate> { it.score }.thenBy { it.relativePath })
    }

    fun select(gameName: String, paths: List<String>, officialPath: String? = null): ExecutableCandidate? {
        val official = officialPath?.replace('\\', '/')?.trim()?.removePrefix("./")?.trimStart('/')
        if (!official.isNullOrBlank()) {
            val exact = paths.firstOrNull { it.equals(official, ignoreCase = true) }
            if (exact != null) return ExecutableCandidate(exact, 1000, listOf("official-path"))
            val leaf = official.substringAfterLast('/').lowercase()
            val byName = paths.firstOrNull {
                it.substringAfterLast('/').equals(leaf, ignoreCase = true) &&
                    !it.contains("/redist/", ignoreCase = true) &&
                    !it.contains("_CommonRedist", ignoreCase = true)
            }
            if (byName != null) return ExecutableCandidate(byName, 700, listOf("official-name"))
        }
        return preferred(gameName, paths, official)
    }

    fun preferred(gameName: String, relativePaths: List<String>, officialPath: String? = null): ExecutableCandidate? {
        val ranked = rank(gameName, relativePaths, officialPath)
        val best = ranked.firstOrNull() ?: return null
        if (best.score < 40) return null
        return best
    }

    private fun score(gameName: String, path: String, official: String?): ExecutableCandidate {
        val reasons = mutableListOf<String>()
        var score = 0
        val name = path.substringAfterLast('/').lowercase()
        if (official != null && path.equals(official, ignoreCase = true)) {
            reasons += "official-path"
            score += 1000
        } else if (official != null && name == official.substringAfterLast('/').lowercase()) {
            reasons += "official-name"
            score += 700
        }
        if (name.endsWith("win64-shipping.exe") || path.contains("/Binaries/Win64/", ignoreCase = true)) {
            reasons += "unreal"
            score += 220
        }
        if (path.contains("_Data/", ignoreCase = true)) {
            reasons += "unity-data"
            score += 80
        }
        val foldedGame = gameName.lowercase().filter { it.isLetterOrDigit() }
        val foldedExe = name.removeSuffix(".exe").filter { it.isLetterOrDigit() }
        if (foldedGame.isNotEmpty() && (foldedExe.contains(foldedGame) || foldedGame.contains(foldedExe))) {
            reasons += "name"
            score += 120
        }
        val auxiliary = listOf(
            "setup", "install", "unins", "uninstall", "crash", "updater", "update",
            "vcredist", "dxsetup", "config", "quicksfv", "dotnet", "handler.exe",
        )
        if (auxiliary.any { name.contains(it) } || path.contains("/redist/", ignoreCase = true) || path.contains("_CommonRedist", ignoreCase = true)) {
            reasons += "auxiliary"
            score -= 300
        }
        if (path.count { it == '/' } == 0) {
            reasons += "root"
            score += 30
        }
        if (score == 0) reasons += "executable"
        return ExecutableCandidate(path, score, reasons)
    }
}
