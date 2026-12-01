package app.gamenative.ui.screen.cerberus

import android.content.Context
import android.os.StatFs
import app.gamenative.install.DownloadInstallBridge
import app.gamenative.install.GameInstaller
import app.gamenative.install.InstallState
import app.gamenative.install.PayloadLocator
import app.gamenative.library.LibraryRepository
import app.gamenative.torrent.TorrentEngine
import app.gamenative.torrent.TorrentJob
import app.gamenative.torrent.TorrentState
import app.gamenative.utils.ContainerUtils
import app.gamenative.utils.CustomGameScanner
import java.io.File
import timber.log.Timber

internal object CerberusInstalls {
    fun playable(folder: File?): Boolean {
        if (folder == null || !folder.isDirectory) return false
        val inspected = GameInstaller.inspect(folder)
        return inspected.state == InstallState.READY ||
            inspected.executables.any { PayloadLocator.isGameExecutable(it) }
    }

    /** The recorded folder, or the internal copy with the same name when the original no longer has the game. */
    fun resolvePlayableFolder(folder: File?): File? {
        if (playable(folder)) return folder
        val name = folder?.name?.takeIf { it.isNotBlank() } ?: return null
        return CustomGameScanner.scanRootPaths
            .map { File(it, name) }
            .firstOrNull { playable(it) }
    }

    /**
     * Registers the folder and creates the container once the game files are in place,
     * so Play and the container settings are available without a second attempt.
     */
    fun prepareRuntime(context: Context, folder: File): File {
        val resolved = resolvePlayableFolder(folder) ?: folder
        val target = leaveEmulatedStorage(resolved)
        if (!playable(target)) return target
        GameInstaller.install(context, target)
        val item = CustomGameScanner.createLibraryItemFromFolder(target.absolutePath) ?: return target
        val existed = ContainerUtils.hasContainer(context, item.appId)
        runCatching { ContainerUtils.getOrCreateContainer(context, item.appId) }
            .onFailure { Timber.tag("CerberusInstall").w(it, "Container was not created for %s", item.appId) }
        if (!existed && ContainerUtils.hasContainer(context, item.appId)) {
            val container = ContainerUtils.getContainer(context, item.appId)
            if (!container.isLoadMods) {
                container.setLoadMods(true)
                container.saveData()
            }
        }
        pointContainerAt(context, item.appId, target)
        return target
    }

    private fun leaveEmulatedStorage(folder: File): File {
        if (!CustomGameScanner.isPrimaryEmulatedVolume(folder.absolutePath)) return folder
        val moved = CustomGameScanner.migrateToInternalStorage(folder.absolutePath) ?: return folder
        return File(moved)
    }

    private fun pointContainerAt(context: Context, appId: String, folder: File) {
        if (!ContainerUtils.hasContainer(context, appId)) return
        val container = ContainerUtils.getContainer(context, appId)
        val current = ContainerUtils.getADrivePath(container.drives)
        if (current != null && File(current).path == folder.path) return
        container.drives = replaceDrive(container.drives, "A", folder.absolutePath)
        container.saveData()
    }

    private fun replaceDrive(drives: String, letter: String, path: String): String {
        val parts = mutableListOf<Pair<String, String>>()
        for (drive in com.winlator.container.Container.drivesIterator(drives)) {
            parts.add(drive[0] to drive[1])
        }
        if (parts.none { it.first.equals(letter, ignoreCase = true) }) {
            parts.add(0, letter to path)
        }
        return parts.joinToString("") { (drive, drivePath) ->
            val use = if (drive.equals(letter, ignoreCase = true)) path else drivePath
            "$drive:$use"
        }
    }

    suspend fun restoreReadyDownloads(context: Context, repository: LibraryRepository) {
        val jobs = runCatching { TorrentEngine.snapshot(context) }.getOrDefault(emptyList())
            .filter { it.state == TorrentState.COMPLETED }
        val games = repository.all()
        repairContainerDrives(context)
        for (game in games) {
            val own = game.folder?.let { resolvePlayableFolder(File(it)) }
            if (playable(own)) {
                if (game.installState != InstallState.READY.name) {
                    own?.let { folder ->
                        val inspected = GameInstaller.inspect(folder)
                        if (inspected.state == InstallState.READY) {
                            repository.adoptReadyFolder(game.id, inspected)
                        }
                    }
                }
                continue
            }
            val job = jobs.firstOrNull { it.catalogueIdentity == game.id || it.catalogueIdentity == game.catalogueIdentity }
                ?: continue
            val downloaded = resolvePlayableFolder(File(job.saveDir)) ?: File(job.saveDir)
            if (!playable(downloaded)) continue
            val inspected = GameInstaller.inspect(downloaded)
            if (inspected.state == InstallState.READY) {
                repository.adoptReadyFolder(game.id, inspected)
                prepareRuntime(context, downloaded)
            }
        }
    }

    suspend fun run(
        context: Context,
        job: TorrentJob,
        password: String?,
        onProgress: (Int) -> Unit,
    ): app.gamenative.install.InstallInspection {
        val folder = File(job.saveDir)
        val available = runCatching { StatFs(folder.absolutePath).availableBytes }.getOrDefault(0L)
        val already = if (password == null) GameInstaller.inspect(folder) else null
        val extracted = if (already?.state == InstallState.READY) {
            already
        } else {
            onProgress(0)
            DownloadInstallBridge.execute(
                DownloadInstallBridge.plan(folder, folder, available),
                removeArchives = app.gamenative.download.DownloadPreferences.removeArchivesAfterInstall(context),
                password = password,
                onProgress = onProgress,
            )
        }
        val appId = job.catalogueIdentity?.removePrefix("steam:")?.toLongOrNull()
        val inspection = if (extracted.state == InstallState.FAILED) {
            extracted
        } else {
            app.gamenative.download.InstallationPipeline(
                app.gamenative.download.SteamAppInfoProvider.create(context),
            ).prepare(
                folder = File(extracted.folder),
                appId = appId,
                options = app.gamenative.download.DownloadPreferences.options(context),
                gameName = job.name,
            )
        }
        if (inspection.state == InstallState.READY) {
            val settled = prepareRuntime(context, File(inspection.folder))
            return if (settled.path == File(inspection.folder).path) {
                inspection
            } else {
                inspection.copy(folder = settled.absolutePath)
            }
        }
        return inspection
    }

    fun repairContainerDrives(context: Context) {
        val manager = com.winlator.container.ContainerManager(context)
        for (container in manager.containers) {
            val current = ContainerUtils.getADrivePath(container.drives)?.let { File(it) } ?: continue
            val resolved = resolvePlayableFolder(current) ?: continue
            if (current.path == resolved.path) continue
            container.drives = replaceDrive(container.drives, "A", resolved.absolutePath)
            container.saveData()
        }
    }
}
