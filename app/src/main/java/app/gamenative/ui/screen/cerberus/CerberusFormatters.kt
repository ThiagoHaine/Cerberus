package app.gamenative.ui.screen.cerberus

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import app.gamenative.R
import app.gamenative.catalogue.CatalogueGenres
import app.gamenative.library.LibraryAction
import app.gamenative.torrent.TorrentState
import java.util.Locale

data class CerberusStatusVisual(
    @StringRes val labelRes: Int,
    val dotColor: Color,
    val contentColor: Color,
    val containerColor: Color,
)

fun cerberusSourceAvailable(): CerberusStatusVisual = CerberusStatusVisual(
    labelRes = R.string.explore_on_source,
    dotColor = CerberusTokens.info,
    contentColor = CerberusTokens.onInfoContainer,
    containerColor = CerberusTokens.infoContainer,
)

fun cerberusInstallStatus(installState: String): CerberusStatusVisual = when (installState) {
    "READY" -> CerberusStatusVisual(
        labelRes = R.string.cerberus_status_ready,
        dotColor = CerberusTokens.success,
        contentColor = CerberusTokens.onSuccessContainer,
        containerColor = CerberusTokens.successContainer,
    )
    "CATALOGUE" -> CerberusStatusVisual(
        labelRes = R.string.cerberus_status_catalogue,
        dotColor = CerberusTokens.accentLight,
        contentColor = CerberusTokens.accentLight,
        containerColor = CerberusTokens.accentContainer,
    )
    "PENDING" -> CerberusStatusVisual(
        labelRes = R.string.cerberus_status_pending,
        dotColor = CerberusTokens.warning,
        contentColor = CerberusTokens.onWarningContainer,
        containerColor = CerberusTokens.warningContainer,
    )
    "AWAITING_SESSION" -> CerberusStatusVisual(
        labelRes = R.string.cerberus_status_awaiting_session,
        dotColor = CerberusTokens.warning,
        contentColor = CerberusTokens.onWarningContainer,
        containerColor = CerberusTokens.warningContainer,
    )
    "INSTALLING" -> CerberusStatusVisual(
        labelRes = R.string.cerberus_status_installing,
        dotColor = CerberusTokens.info,
        contentColor = CerberusTokens.onInfoContainer,
        containerColor = CerberusTokens.infoContainer,
    )
    "MISSING" -> CerberusStatusVisual(
        labelRes = R.string.cerberus_status_missing,
        dotColor = CerberusTokens.danger,
        contentColor = CerberusTokens.onDangerContainer,
        containerColor = CerberusTokens.dangerContainer,
    )
    "FAILED" -> CerberusStatusVisual(
        labelRes = R.string.cerberus_status_failed,
        dotColor = CerberusTokens.danger,
        contentColor = CerberusTokens.onDangerContainer,
        containerColor = CerberusTokens.dangerContainer,
    )
    "REMOVING" -> CerberusStatusVisual(
        labelRes = R.string.cerberus_status_removing,
        dotColor = CerberusTokens.textMuted,
        contentColor = CerberusTokens.textSecondary,
        containerColor = CerberusTokens.bgSurfaceHigh,
    )
    else -> CerberusStatusVisual(
        labelRes = R.string.cerberus_status_catalogue,
        dotColor = CerberusTokens.textMuted,
        contentColor = CerberusTokens.textSecondary,
        containerColor = CerberusTokens.bgSurfaceHigh,
    )
}

fun cerberusTorrentStatus(state: TorrentState): CerberusStatusVisual = when (state) {
    TorrentState.QUEUED -> CerberusStatusVisual(
        labelRes = R.string.cerberus_torrent_queued,
        dotColor = CerberusTokens.textSecondary,
        contentColor = CerberusTokens.textSecondary,
        containerColor = CerberusTokens.bgSurfaceHigh,
    )
    TorrentState.DOWNLOADING -> CerberusStatusVisual(
        labelRes = R.string.cerberus_torrent_downloading,
        dotColor = CerberusTokens.accentBright,
        contentColor = CerberusTokens.accentLight,
        containerColor = CerberusTokens.accentContainer,
    )
    TorrentState.PAUSED -> CerberusStatusVisual(
        labelRes = R.string.cerberus_torrent_paused,
        dotColor = CerberusTokens.warning,
        contentColor = CerberusTokens.onWarningContainer,
        containerColor = CerberusTokens.warningContainer,
    )
    TorrentState.COMPLETED -> CerberusStatusVisual(
        labelRes = R.string.cerberus_torrent_completed,
        dotColor = CerberusTokens.success,
        contentColor = CerberusTokens.onSuccessContainer,
        containerColor = CerberusTokens.successContainer,
    )
    TorrentState.FAILED -> CerberusStatusVisual(
        labelRes = R.string.cerberus_torrent_failed,
        dotColor = CerberusTokens.danger,
        contentColor = CerberusTokens.onDangerContainer,
        containerColor = CerberusTokens.dangerContainer,
    )
    TorrentState.CANCELLED -> CerberusStatusVisual(
        labelRes = R.string.cerberus_torrent_cancelled,
        dotColor = CerberusTokens.textMuted,
        contentColor = CerberusTokens.textSecondary,
        containerColor = CerberusTokens.bgSurfaceHigh,
    )
}

@StringRes
fun cerberusActionLabel(action: LibraryAction): Int = when (action) {
    LibraryAction.PLAY -> R.string.cerberus_play
    LibraryAction.OBTAIN -> R.string.cerberus_obtain
    LibraryAction.RUN_INSTALLER -> R.string.cerberus_run_installer
    LibraryAction.CONFIRM -> R.string.cerberus_choose_exe
    LibraryAction.LOCATE -> R.string.cerberus_locate
    LibraryAction.RETRY -> R.string.cerberus_retry
    LibraryAction.WAIT -> R.string.cerberus_not_ready
}

fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val units = arrayOf("B", "KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var unit = 0
    while (value >= 1024.0 && unit < units.lastIndex) {
        value /= 1024.0
        unit++
    }
    return if (unit == 0) {
        "${bytes} B"
    } else {
        String.format(Locale.getDefault(), "%.1f %s", value, units[unit])
    }
}

fun formatSpeed(bytesPerSec: Int): String = "${formatBytes(bytesPerSec.coerceAtLeast(0).toLong())}/s"

@Composable
fun localizedGenre(description: String): String {
    val res = CatalogueGenres.labelRes(description)
    return if (res != null) stringResource(res) else description
}

fun formatPlayTime(seconds: Long): String {
    val totalMinutes = (seconds / 60L).coerceAtLeast(0L)
    val hours = totalMinutes / 60L
    val minutes = totalMinutes % 60L
    return when {
        hours > 0L && minutes > 0L -> "${hours}h ${minutes}m"
        hours > 0L -> "${hours}h"
        else -> "${totalMinutes}m"
    }
}

fun formatEta(seconds: Long?): String? {
    if (seconds == null || seconds <= 0L) return null
    val hours = seconds / 3600L
    val minutes = (seconds % 3600L) / 60L
    val secs = seconds % 60L
    return when {
        hours > 0L -> "${hours}h ${minutes}m"
        minutes > 0L -> "${minutes}m ${secs}s"
        else -> "${secs}s"
    }
}

/**
 * Resolve capa vertical 2:3 oficial da Steam CDN quando o jogo tem identidade `steam:<appId>`.
 * Caso a imagem 600x900 não exista para títulos antigos, o componente [CerberusCoverPoster]
 * realiza fallback automático para [fallbackUrl] e, em último caso, para o poster estilizado.
 */
fun steamPortraitCoverUrl(identity: String?, fallbackUrl: String?): String? {
    val appId = identity?.removePrefix("steam:")?.toIntOrNull()
    return if (appId != null) {
        "https://shared.fastly.steamstatic.com/store_item_assets/steam/apps/$appId/library_600x900.jpg"
    } else {
        fallbackUrl
    }
}

/** Header 460 px. Entra antes da miniatura da busca, que fica ilegível no card 2:3. */
fun steamHeaderArtwork(identity: String?): String? {
    val appId = identity?.removePrefix("steam:")?.toIntOrNull() ?: return null
    return "https://shared.fastly.steamstatic.com/store_item_assets/steam/apps/$appId/header.jpg"
}

fun steamCoverExtras(identity: String?, vararg supplied: String?): List<String> {
    val appId = identity?.removePrefix("steam:")?.toIntOrNull()
    val cdn = if (appId != null) {
        listOf(
            "https://cdn.akamai.steamstatic.com/steam/apps/$appId/library_600x900.jpg",
            "https://cdn.akamai.steamstatic.com/steam/apps/$appId/header.jpg",
        )
    } else {
        emptyList()
    }
    return (supplied.filterNotNull() + cdn).filter { it.isNotBlank() }.distinct()
}

fun steamHeroBannerUrl(identity: String?, backgroundUrl: String?, headerUrl: String?): String? {
    if (!backgroundUrl.isNullOrBlank()) return backgroundUrl
    val appId = identity?.removePrefix("steam:")?.toIntOrNull()
    if (appId != null) {
        return "https://shared.fastly.steamstatic.com/store_item_assets/steam/apps/$appId/library_hero.jpg"
    }
    return headerUrl
}
