package app.gamenative.download

import java.io.File

data class LaunchOption(
    val executable: String,
    val workingDirectory: String?,
    val arguments: String?,
    val operatingSystem: String?,
)

data class CachedLaunch(
    val appId: Long,
    val options: List<LaunchOption>,
    val origin: String,
    val fetchedAt: Long,
)

/**
 * Cache local de opções de inicialização. O AppInfo/PICS da Steam exige o
 * protocolo do cliente e não uma consulta anônima de ficha. Sem credencial e
 * sem scraping, a heurística e a escolha manual continuam válidas.
 */
class GameLaunchMetadataProvider(private val directory: File) {
    fun cached(appId: Long): CachedLaunch? {
        val file = File(directory, "$appId.launch")
        if (!file.isFile) return null
        val lines = file.readLines()
        if (lines.size < 2) return null
        val origin = lines[0].substringAfter("origin=")
        val fetchedAt = lines[1].substringAfter("fetchedAt=").toLongOrNull() ?: return null
        val options = lines.drop(2).mapNotNull { line ->
            val parts = line.split('\t')
            if (parts.isEmpty() || parts[0].isBlank()) null
            else LaunchOption(
                executable = parts[0],
                workingDirectory = parts.getOrNull(1)?.ifBlank { null },
                arguments = parts.getOrNull(2)?.ifBlank { null },
                operatingSystem = parts.getOrNull(3)?.ifBlank { null },
            )
        }
        return CachedLaunch(appId, options, origin, fetchedAt)
    }

    fun remember(appId: Long, options: List<LaunchOption>, origin: String, fetchedAt: Long) {
        directory.mkdirs()
        val body = buildString {
            append("origin=").append(origin).append('\n')
            append("fetchedAt=").append(fetchedAt).append('\n')
            options.forEach { option ->
                append(option.executable).append('\t')
                append(option.workingDirectory.orEmpty()).append('\t')
                append(option.arguments.orEmpty()).append('\t')
                append(option.operatingSystem.orEmpty()).append('\n')
            }
        }
        File(directory, "$appId.launch").writeText(body)
    }
}
