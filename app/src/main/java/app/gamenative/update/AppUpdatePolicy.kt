package app.gamenative.update

import java.net.URI
import java.util.Locale
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

data class AppRelease(
    val tagName: String,
    val title: String,
    val changelog: String,
    val apkName: String,
    val downloadUrl: String,
    val sizeBytes: Long,
    val sha256: String?,
)

/**
 * A tag `v0.4.3` e a versionName `0.4.3` são a mesma versão.
 * O APK tem de ser um asset `.apk` publicado em
 * `https://github.com/ThiagoHaine/Cerberus/releases/download/`.
 */
object AppUpdatePolicy {
    const val LATEST_URL = "https://api.github.com/repos/ThiagoHaine/Cerberus/releases/latest"
    const val USER_AGENT = "Cerberus"
    const val GITHUB_ACCEPT = "application/vnd.github+json"
    const val API_HOST = "api.github.com"

    private const val DOWNLOAD_PREFIX = "/ThiagoHaine/Cerberus/releases/download/"
    private val redirectHosts = setOf(
        "github.com",
        "objects.githubusercontent.com",
        "release-assets.githubusercontent.com",
        "github-releases.githubusercontent.com",
    )
    private val json = Json { ignoreUnknownKeys = true }

    fun versionsDiffer(installed: String, tag: String): Boolean {
        return normalizeVersion(installed) != normalizeVersion(tag)
    }

    fun normalizeVersion(raw: String): String {
        val trimmed = raw.trim()
        val stripped = if (trimmed.length > 1 && (trimmed[0] == 'v' || trimmed[0] == 'V')) {
            trimmed.substring(1)
        } else {
            trimmed
        }
        return stripped.lowercase(Locale.US)
    }

    fun parseRelease(body: String): AppRelease? {
        val payload = try {
            json.decodeFromString<GithubReleasePayload>(body)
        } catch (_: Exception) {
            return null
        }
        val tag = payload.tagName?.trim().orEmpty()
        if (tag.isEmpty()) return null
        val apk = pickApk(payload.assets.orEmpty(), tag) ?: return null
        val url = apk.browserDownloadUrl?.trim().orEmpty()
        if (!isAllowedDownloadUrl(url)) return null
        val name = apk.name?.trim().orEmpty()
        if (name.isEmpty()) return null
        return AppRelease(
            tagName = tag,
            title = payload.name?.trim().orEmpty().ifEmpty { tag },
            changelog = payload.body?.trim().orEmpty(),
            apkName = name,
            downloadUrl = url,
            sizeBytes = (apk.size ?: 0L).coerceAtLeast(0L),
            sha256 = parseDigest(apk.digest),
        )
    }

    internal fun pickApk(assets: List<GithubAssetPayload>, tag: String): GithubAssetPayload? {
        val apks = assets.filter(::isApkAsset)
        if (apks.isEmpty()) return null
        val version = normalizeVersion(tag)
        if (version.isEmpty()) return apks.first()
        return apks.firstOrNull { asset ->
            asset.name.orEmpty().contains(version, ignoreCase = true)
        } ?: apks.first()
    }

    fun isAllowedDownloadUrl(raw: String): Boolean {
        val uri = httpsUri(raw) ?: return false
        if (!uri.host.equals("github.com", ignoreCase = true)) return false
        val path = uri.rawPath ?: return false
        if (path.contains("..")) return false
        if (!path.startsWith(DOWNLOAD_PREFIX)) return false
        val rest = path.removePrefix(DOWNLOAD_PREFIX)
        val slash = rest.indexOf('/')
        if (slash <= 0 || slash >= rest.lastIndex) return false
        return rest.substring(slash + 1).endsWith(".apk", ignoreCase = true)
    }

    fun isAllowedRedirect(raw: String): Boolean {
        val uri = httpsUri(raw) ?: return false
        val host = uri.host?.lowercase(Locale.US) ?: return false
        return host in redirectHosts
    }

    fun parseDigest(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val trimmed = raw.trim()
        if (!trimmed.startsWith("sha256:", ignoreCase = true)) return null
        val hex = trimmed.substringAfter(':').trim()
        if (hex.length != 64) return null
        if (hex.any { it !in '0'..'9' && it !in 'a'..'f' && it !in 'A'..'F' }) return null
        return hex.lowercase(Locale.US)
    }

    private fun isApkAsset(asset: GithubAssetPayload): Boolean {
        val name = asset.name?.trim().orEmpty()
        if (!name.endsWith(".apk", ignoreCase = true)) return false
        val type = asset.contentType?.trim().orEmpty()
        if (type.isEmpty()) return true
        return type.equals("application/vnd.android.package-archive", ignoreCase = true)
    }

    private fun httpsUri(raw: String): URI? {
        val uri = try {
            URI(raw.trim())
        } catch (_: Exception) {
            return null
        }
        if (!uri.scheme.equals("https", ignoreCase = true)) return null
        if (!uri.rawUserInfo.isNullOrEmpty()) return null
        if (uri.host.isNullOrBlank()) return null
        return uri
    }
}

@Serializable
internal data class GithubReleasePayload(
    @SerialName("tag_name") val tagName: String? = null,
    val name: String? = null,
    val body: String? = null,
    val assets: List<GithubAssetPayload>? = null,
)

@Serializable
internal data class GithubAssetPayload(
    val name: String? = null,
    @SerialName("browser_download_url") val browserDownloadUrl: String? = null,
    @SerialName("content_type") val contentType: String? = null,
    val size: Long? = null,
    val digest: String? = null,
)
