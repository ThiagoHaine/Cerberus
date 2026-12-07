package app.gamenative.library

import android.content.Context

/**
 * Library ids whose automatic pin was refused from the status menu.
 * Kept out of the library schema. "Criar" and "Recriar" clear the id.
 */
internal object LauncherSuppressionStore {
    private const val PREF = "cerberus_launcher_suppression"
    private const val KEY = "ids"

    fun isSuppressed(context: Context, libraryId: String): Boolean =
        read(context).contains(libraryId)

    fun suppress(context: Context, libraryId: String) = update(context) { it += libraryId }

    fun allow(context: Context, libraryId: String) = update(context) { it -= libraryId }

    private fun read(context: Context): Set<String> =
        prefs(context).getStringSet(KEY, emptySet()).orEmpty().toSet()

    private fun update(context: Context, edit: (MutableSet<String>) -> Unit) {
        val next = read(context).toMutableSet()
        edit(next)
        prefs(context).edit().putStringSet(KEY, next).apply()
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)
}
