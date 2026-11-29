package app.gamenative.download

import app.gamenative.install.GameInstaller
import java.io.File

data class NormalizeChange(val action: String, val from: String, val to: String)

fun interface NormalizeRule {
    fun apply(extracted: File, info: SteamAppInfo?, journal: MutableList<NormalizeChange>): File
}

/**
 * A raiz extraída nem sempre é a raiz do jogo. A regra padrão só escolhe o
 * diretório que contém o executável do AppInfo, sem mover arquivos.
 */
object GameInstallationNormalizer {
    val selectRoot: NormalizeRule = NormalizeRule { extracted, info, journal ->
        val root = select(extracted, info)
        journal += NormalizeChange("select", extracted.absolutePath, root.absolutePath)
        root
    }

    fun normalize(
        extracted: File,
        info: SteamAppInfo?,
        rules: List<NormalizeRule> = listOf(selectRoot),
    ): Pair<File, List<NormalizeChange>> {
        val journal = mutableListOf<NormalizeChange>()
        val root = rules.fold(extracted) { current, rule -> rule.apply(current, info, journal) }
        return root to journal
    }

    fun select(extracted: File, info: SteamAppInfo?): File {
        if (!extracted.isDirectory) return extracted
        val official = info?.primaryWindowsLaunch()?.executable?.replace('\\', '/')?.removePrefix("./")
        if (!official.isNullOrBlank()) {
            val matches = extracted.walkTopDown()
                .onEnter { !it.name.startsWith(".cerberus") }
                .filter { it.isDirectory && File(it, official).isFile }
                .toList()
            if (matches.isNotEmpty()) {
                val named = info.installDir?.let { dir -> matches.firstOrNull { it.name.equals(dir, ignoreCase = true) } }
                return named ?: matches.minBy { it.relativeTo(extracted).path.length }
            }
        }
        val installDir = info?.installDir
        if (!installDir.isNullOrBlank()) {
            val named = extracted.walkTopDown()
                .onEnter { !it.name.startsWith(".cerberus") }
                .firstOrNull { it.isDirectory && it.name.equals(installDir, ignoreCase = true) && hasGameFiles(it) }
            if (named != null) return named
        }
        val topLevelExecutables = GameInstaller.scanExecutables(extracted).filter { !it.contains('/') }
        if (topLevelExecutables.isEmpty()) {
            val children = extracted.listFiles().orEmpty().filter { it.isDirectory && !it.name.startsWith(".") }
            val withGames = children.filter { hasGameFiles(it) }
            if (withGames.size == 1) return withGames.single()
        }
        return extracted
    }

    private fun hasGameFiles(folder: File): Boolean = GameInstaller.scanExecutables(folder).isNotEmpty()
}
