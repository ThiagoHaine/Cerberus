package app.gamenative.download

import android.content.Context

object DownloadPreferences {
    private const val FILE = "cerberus-downloads"
    private const val REMOVE_ARCHIVES = "remove_archives_after_install"

    fun removeArchivesAfterInstall(context: Context): Boolean =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean(REMOVE_ARCHIVES, true)

    fun setRemoveArchivesAfterInstall(context: Context, enabled: Boolean) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putBoolean(REMOVE_ARCHIVES, enabled).apply()
    }
}
