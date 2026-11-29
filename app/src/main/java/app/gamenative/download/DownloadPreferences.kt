package app.gamenative.download

import android.content.Context

object DownloadPreferences {
    private const val FILE = "cerberus-downloads"
    private const val REMOVE_ARCHIVES = "remove_archives_after_install"
    private const val CONSULT_APPINFO = "consult_steam_appinfo"
    private const val AUTO_EXECUTABLE = "auto_executable"
    private const val AUTO_NORMALIZE = "auto_normalize"
    private const val AUTO_PATCHES = "auto_patches"
    private const val KEEP_PATCH_BACKUPS = "keep_patch_backups"

    fun removeArchivesAfterInstall(context: Context): Boolean = read(context, REMOVE_ARCHIVES)

    fun setRemoveArchivesAfterInstall(context: Context, enabled: Boolean) = write(context, REMOVE_ARCHIVES, enabled)

    fun consultAppInfo(context: Context): Boolean = read(context, CONSULT_APPINFO)

    fun setConsultAppInfo(context: Context, enabled: Boolean) = write(context, CONSULT_APPINFO, enabled)

    fun autoExecutable(context: Context): Boolean = read(context, AUTO_EXECUTABLE)

    fun setAutoExecutable(context: Context, enabled: Boolean) = write(context, AUTO_EXECUTABLE, enabled)

    fun autoNormalize(context: Context): Boolean = read(context, AUTO_NORMALIZE)

    fun setAutoNormalize(context: Context, enabled: Boolean) = write(context, AUTO_NORMALIZE, enabled)

    fun autoPatches(context: Context): Boolean = read(context, AUTO_PATCHES)

    fun setAutoPatches(context: Context, enabled: Boolean) = write(context, AUTO_PATCHES, enabled)

    fun keepPatchBackups(context: Context): Boolean = read(context, KEEP_PATCH_BACKUPS)

    fun setKeepPatchBackups(context: Context, enabled: Boolean) = write(context, KEEP_PATCH_BACKUPS, enabled)

    fun options(context: Context) = InstallationOptions(
        consultAppInfo = consultAppInfo(context),
        autoExecutable = autoExecutable(context),
        autoNormalize = autoNormalize(context),
        autoPatches = autoPatches(context),
        keepPatchBackups = keepPatchBackups(context),
    )

    private fun read(context: Context, key: String) =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean(key, true)

    private fun write(context: Context, key: String, enabled: Boolean) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putBoolean(key, enabled).apply()
    }
}
