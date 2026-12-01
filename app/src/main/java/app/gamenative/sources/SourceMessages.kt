package app.gamenative.sources

import android.content.Context
import app.gamenative.R

fun sourceErrorText(context: Context, code: String?): String {
    val res = when (code) {
        "TOO_LARGE" -> R.string.sources_error_too_large
        "INVALID" -> R.string.sources_error_invalid
        "NO_TORRENTS" -> R.string.sources_error_no_torrents
        "NETWORK" -> R.string.sources_error_network
        "FORBIDDEN" -> R.string.sources_error_forbidden
        "BLOCKED" -> R.string.sources_error_blocked
        "INTERRUPTED" -> R.string.sources_error_interrupted
        else -> R.string.sources_error_generic
    }
    return context.getString(res)
}
