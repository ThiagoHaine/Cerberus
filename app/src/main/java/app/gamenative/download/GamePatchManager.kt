package app.gamenative.download

import java.io.File
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class PatchFile(val from: String, val to: String, val overwrite: Boolean = false)

@Serializable
data class PatchManifest(val id: String, val files: List<PatchFile> = emptyList())

data class PatchApplication(val id: String, val applied: List<String>, val backups: List<String>)

/**
 * Aplica um manifesto local. O original é copiado para o backup antes da
 * troca. Uma falha restaura esse patch e não apaga o jogo.
 */
object GamePatchManager {
    private val json = Json { ignoreUnknownKeys = true }
    private const val HISTORY = ".cerberus-patch-history.txt"

    fun manifest(file: File): PatchManifest? =
        runCatching { json.decodeFromString(PatchManifest.serializer(), file.readText()) }.getOrNull()

    fun apply(
        gameRoot: File,
        manifest: PatchManifest,
        sourceRoot: File,
        keepBackup: Boolean = true,
    ): PatchApplication {
        if (manifest.id.isBlank()) throw PatchConflict("The patch has no id")
        val backupRoot = File(gameRoot, ".cerberus-patch-backup/${manifest.id}")
        val applied = mutableListOf<String>()
        val backups = mutableListOf<String>()
        try {
            manifest.files.forEach { entry ->
                val source = File(sourceRoot, entry.from)
                val target = safe(gameRoot, entry.to) ?: throw PatchConflict("Unsafe path ${entry.to}")
                if (!source.isFile) throw PatchConflict("Missing ${entry.from}")
                if (target.exists() && !entry.overwrite) throw PatchConflict("Conflict ${entry.to}")
                if (target.isFile && keepBackup) {
                    val backup = File(backupRoot, entry.to)
                    backup.parentFile?.mkdirs()
                    target.copyTo(backup, overwrite = true)
                    backups += entry.to
                }
                target.parentFile?.mkdirs()
                source.copyTo(target, overwrite = true)
                applied += entry.to
            }
        } catch (error: Exception) {
            restore(gameRoot, manifest.id, applied, backups)
            throw error
        }
        appendHistory(gameRoot, manifest.id)
        return PatchApplication(manifest.id, applied, backups)
    }

    fun applyAuthorized(gameRoot: File, keepBackup: Boolean = true): List<PatchApplication> {
        val directory = File(gameRoot, ".cerberus-patches")
        if (!directory.isDirectory) return emptyList()
        val done = history(gameRoot)
        return directory.listFiles().orEmpty()
            .filter { it.extension.equals("json", ignoreCase = true) }
            .mapNotNull { manifest(it)?.let { parsed -> parsed to it.parentFile } }
            .filter { (parsed, _) -> parsed.id !in done }
            .map { (parsed, parent) -> apply(gameRoot, parsed, parent, keepBackup) }
    }

    fun rollback(gameRoot: File, patchId: String): Boolean {
        val backupRoot = File(gameRoot, ".cerberus-patch-backup/$patchId")
        if (!backupRoot.isDirectory) return false
        backupRoot.walkTopDown().filter { it.isFile }.forEach { backup ->
            val relative = backup.relativeTo(backupRoot).path
            val target = safe(gameRoot, relative) ?: return@forEach
            target.parentFile?.mkdirs()
            backup.copyTo(target, overwrite = true)
        }
        backupRoot.deleteRecursively()
        appendHistory(gameRoot, "rollback:$patchId")
        return true
    }

    private fun restore(gameRoot: File, patchId: String, applied: List<String>, backups: List<String>) {
        val backupRoot = File(gameRoot, ".cerberus-patch-backup/$patchId")
        backups.forEach { relative ->
            val backup = File(backupRoot, relative)
            val target = safe(gameRoot, relative) ?: return@forEach
            if (backup.isFile) backup.copyTo(target, overwrite = true)
        }
        applied.filter { it !in backups }.forEach { relative ->
            safe(gameRoot, relative)?.delete()
        }
        backupRoot.deleteRecursively()
    }

    private fun history(gameRoot: File): Set<String> =
        File(gameRoot, HISTORY).takeIf { it.isFile }?.readLines()?.map { it.substringBefore('\t') }?.toSet().orEmpty()

    private fun appendHistory(gameRoot: File, id: String) {
        File(gameRoot, HISTORY).appendText("$id\t${System.currentTimeMillis()}\n")
    }

    private fun safe(root: File, relative: String): File? {
        val normalized = relative.replace('\\', '/').trim().trimStart('/')
        if (normalized.isEmpty() || normalized.contains("..")) return null
        val target = normalized.split('/').fold(root) { parent, part -> File(parent, part) }
        val rootPath = root.canonicalFile.path
        val targetPath = target.canonicalFile.path
        return if (targetPath == rootPath || targetPath.startsWith(rootPath + File.separator)) target else null
    }
}

class PatchConflict(message: String) : Exception(message)
