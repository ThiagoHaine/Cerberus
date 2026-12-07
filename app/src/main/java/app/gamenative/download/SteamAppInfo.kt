package app.gamenative.download

import app.gamenative.Constants
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

@Serializable
data class SteamLaunchConfig(
    val executable: String,
    val arguments: String? = null,
    val workingDirectory: String? = null,
    val operatingSystem: String? = null,
    val architecture: String? = null,
    val description: String? = null,
    val type: String? = null,
)

@Serializable
data class SteamAppInfo(
    val appId: Long,
    val name: String? = null,
    val installDir: String? = null,
    val launches: List<SteamLaunchConfig> = emptyList(),
) {
    fun windowsLaunches(): List<SteamLaunchConfig> {
        val windows = launches.filter { launch ->
            val systems = launch.operatingSystem?.lowercase()?.split(',')?.map { it.trim() }.orEmpty()
            systems.isEmpty() || systems.any { it == "windows" }
        }
        return windows.sortedWith(
            compareByDescending<SteamLaunchConfig> { it.architecture?.contains("64") == true }
                .thenByDescending { it.type.equals("default", ignoreCase = true) },
        )
    }

    fun primaryWindowsLaunch(): SteamLaunchConfig? = windowsLaunches().firstOrNull()
}

/**
 * Ícone quadrado publicado pelo steamcmd em `common.clienticon` (ou `common.icon`).
 * O hash é o mesmo que a CDN da Steam serve em `Constants.Library.ICON_URL`.
 */
data class SteamClientIcon(val appId: Long, val hash: String, val extension: String) {
    val url: String
        get() = Constants.Library.ICON_URL + "$appId/$hash.$extension"
}

/**
 * Lê `data.{appId}.config.launch` no formato público do steamcmd.
 * As entradas usam chaves numéricas, não um array. Windows vem primeiro.
 */
object SteamAppInfoParser {
    private val json = Json { ignoreUnknownKeys = true }

    fun parse(body: String, appId: Long): SteamAppInfo? {
        val app = readApp(body, appId) ?: return null
        val common = app["common"] as? JsonObject
        val config = app["config"] as? JsonObject
        val launches = readLaunches(config?.get("launch"))
        return SteamAppInfo(
            appId = appId,
            name = common.string("name"),
            installDir = config.string("installdir"),
            launches = launches,
        )
    }

    /**
     * Prefere `clienticon` (.ico), o ícone do cliente. `icon` (.jpg) só entra
     * quando o cliente não publicou hash. Hash que não é SHA-1 é ignorado.
     */
    fun clientIcon(body: String, appId: Long): SteamClientIcon? {
        val common = readApp(body, appId)?.get("common") as? JsonObject ?: return null
        sha1(common.string("clienticon"))?.let { return SteamClientIcon(appId, it, "ico") }
        sha1(common.string("icon"))?.let { return SteamClientIcon(appId, it, "jpg") }
        return null
    }

    private fun readApp(body: String, appId: Long): JsonObject? {
        val root = try {
            json.parseToJsonElement(body).jsonObject
        } catch (_: Exception) {
            return null
        }
        val status = root["status"]?.jsonPrimitive?.contentOrNull
        if (status != null && !status.equals("success", ignoreCase = true)) return null
        val data = root["data"]?.jsonObject ?: return null
        return data[appId.toString()]?.jsonObject
            ?: data.entries.firstOrNull()?.value as? JsonObject
    }

    private fun readLaunches(node: kotlinx.serialization.json.JsonElement?): List<SteamLaunchConfig> {
        val objects = when (node) {
            is JsonArray -> node.mapNotNull { it as? JsonObject }
            is JsonObject -> node.values.mapNotNull { it as? JsonObject }
            else -> emptyList()
        }
        return objects.mapNotNull { entry ->
            val executable = entry.string("executable")?.trim().orEmpty()
            if (executable.isEmpty()) return@mapNotNull null
            val config = entry["config"] as? JsonObject
            SteamLaunchConfig(
                executable = executable.removePrefix("./").replace('\\', '/'),
                arguments = entry.string("arguments") ?: entry.string("args"),
                workingDirectory = entry.string("workingdir") ?: entry.string("workingdirectory"),
                operatingSystem = config.string("oslist"),
                architecture = config.string("osarch"),
                description = entry.string("description"),
                type = entry.string("type"),
            )
        }
    }

    private fun JsonObject?.string(key: String): String? =
        this?.get(key)?.jsonPrimitive?.contentOrNull?.trim()?.ifEmpty { null }

    private fun sha1(value: String?): String? {
        val hash = value?.lowercase() ?: return null
        if (hash.length != 40 || hash.any { it !in '0'..'9' && it !in 'a'..'f' }) return null
        return hash
    }
}
