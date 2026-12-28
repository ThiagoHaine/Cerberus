package app.gamenative.ui.screen.cerberus

import android.content.Context
import android.os.StatFs
import app.gamenative.install.DownloadInstallBridge
import app.gamenative.install.FitGirlExtractor
import app.gamenative.install.FitGirlExtractorTool
import app.gamenative.install.FitGirlRepackDetector
import app.gamenative.install.GameInstaller
import app.gamenative.install.InstallState
import app.gamenative.install.PayloadKind
import app.gamenative.install.PayloadLocator
import app.gamenative.library.LibraryGame
import app.gamenative.library.LibraryRepository
import app.gamenative.torrent.TorrentEngine
import app.gamenative.torrent.TorrentJob
import app.gamenative.torrent.TorrentService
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

    /**
     * Downloads UI: the torrent [saveDir] may still hold FitGirl bins while the playable
     * game lives under CustomGames / a nested pack. Prefer a library READY folder that
     * still has a game exe; otherwise inspect/finalize the save tree.
     */
    fun isReadyForPlay(saveDir: File, installed: LibraryGame?): Boolean {
        installed
            ?.takeIf { it.installState == InstallState.READY.name }
            ?.folder
            ?.let { path -> if (playable(File(path))) return true }
        val candidates = linkedSetOf<File>()
        resolvePlayableFolder(saveDir)?.let { candidates += it }
        candidates += saveDir
        saveDir.listFiles()
            ?.filter { it.isDirectory && !it.name.startsWith(".") }
            ?.forEach { child ->
                resolvePlayableFolder(child)?.let { candidates += it }
                candidates += child
            }
        for (candidate in candidates) {
            if (playable(candidate)) return true
            if (app.gamenative.install.FitGirlExtractor.isFitGirl(candidate) ||
                app.gamenative.install.FitGirlExtractor.hasStaging(candidate) ||
                File(candidate, app.gamenative.install.FitGirlExtractorTool.EXE_NAME).isFile
            ) {
                val finalized = app.gamenative.install.FitGirlExtractor.finalizeIfNeeded(candidate)
                if (finalized.state == InstallState.READY) return true
            }
        }
        return false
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
     * True when Install should relaunch the FitGirl Wine session instead of re-planning the
     * (possibly emptied) torrent saveDir. `prepareRuntime` migrates the pack to CustomGames.
     */
    fun canResumeFitGirlSession(game: LibraryGame?): Boolean {
        val folder = resolveLibraryInstallFolder(game) ?: game?.folder?.let { File(it) } ?: return false
        val pack = FitGirlRepackDetector.packRoot(folder) ?: folder
        val toolPresent = File(pack, FitGirlExtractorTool.EXE_NAME).isFile ||
            File(pack, FitGirlExtractorTool.BAT_NAME).isFile ||
            File(pack, FitGirlExtractorTool.LEGACY_EXE_NAME).isFile
        if (!FitGirlRepackDetector.matches(pack) && !toolPresent) return false
        val state = game?.installState
        return state == InstallState.AWAITING_SESSION.name ||
            state == InstallState.INSTALLING.name ||
            state == InstallState.FAILED.name ||
            FitGirlExtractor.hasStaging(pack)
    }

    /** Library folder may still point at an emptied torrent saveDir after migrate. */
    fun resolveLibraryInstallFolder(game: LibraryGame?): File? {
        if (game == null) return null
        game.folder?.let { path -> findPayloadRoot(File(path)) }?.let { return it }
        val names = linkedSetOf<String>()
        game.folder?.let { names += File(it).name }
        game.title.takeIf { it.isNotBlank() }?.let { names += it }
        // "Cuphead: Game & Soundtrack…" must still match "Cuphead [FitGirl Repack]".
        val tokens = linkedSetOf<String>()
        for (name in names) {
            name.lowercase()
                .split(Regex("[^a-z0-9]+"))
                .filter { it.length >= 4 && it != "fitgirl" && it != "repack" }
                .forEach { tokens += it }
        }
        for (root in CustomGameScanner.scanRootPaths) {
            for (name in names) {
                findPayloadRoot(File(root, name))?.let { return it }
            }
            File(root).listFiles()
                ?.asSequence()
                ?.filter { it.isDirectory && !it.name.startsWith(".") }
                ?.firstOrNull { candidate ->
                    val lower = candidate.name.lowercase()
                    names.any { name ->
                        candidate.name.equals(name, ignoreCase = true) ||
                            name.contains(candidate.name, ignoreCase = true) ||
                            candidate.name.contains(name.take(24), ignoreCase = true)
                    } || tokens.any { token -> lower.contains(token) }
                }
                ?.let { findPayloadRoot(it) }
                ?.let { return it }
        }
        return game.folder?.let { File(it) }?.takeIf { it.isDirectory }
    }

    /**
     * Recorded path when it still has a payload. Otherwise the same folder name under
     * another install root — [prepareRuntime] moves an emulated download out from under
     * the torrent saveDir, and an installer-only tree is not "playable".
     */
    internal fun resolvePayloadFolder(recorded: File, roots: List<File>): File {
        findPayloadRoot(recorded)?.let { return it }
        val name = recorded.name.takeIf { it.isNotBlank() } ?: return recorded
        for (root in roots) {
            val candidate = File(root, name)
            if (candidate.absolutePath == recorded.absolutePath) continue
            findPayloadRoot(candidate)?.let { return it }
        }
        return recorded
    }

    fun resolvePayloadFolder(recorded: File): File =
        resolvePayloadFolder(recorded, CustomGameScanner.scanRootPaths.map { File(it) })

    /**
     * Payload folder for Install: prefer an intact tree under [job.saveDir],
     * then the library folder, then the same folder name on another install root.
     */
    fun resolveInstallFolder(job: TorrentJob, libraryGame: LibraryGame?): File {
        val saveDir = File(job.saveDir)
        resolvePayloadFolder(saveDir).takeIf { findPayloadRoot(it) != null }?.let { return it }
        // saveDir is often empty after the pack is migrated. The library title still
        // matches the CustomGames folder ("The Long Dark…", not the torrent hash).
        libraryGame?.let { resolveLibraryInstallFolder(it) }
            ?.takeIf { findPayloadRoot(it) != null }
            ?.let { return it }
        val names = linkedSetOf<String>()
        job.name.takeIf { it.isNotBlank() }?.let { names += it }
        saveDir.name.takeIf { it.isNotBlank() }?.let { names += it }
        libraryGame?.folder?.let { names += File(it).name }
        saveDir.listFiles()?.mapTo(names) { it.name }
        for (root in CustomGameScanner.scanRootPaths) {
            for (name in names) {
                findPayloadRoot(File(root, name))?.let { return it }
            }
            File(root).listFiles()
                ?.asSequence()
                ?.filter { it.isDirectory && !it.name.startsWith(".") }
                ?.mapNotNull { findPayloadRoot(it) }
                ?.firstOrNull { candidate ->
                    names.any { name ->
                        candidate.name.equals(name, ignoreCase = true) ||
                            candidate.path.contains(name, ignoreCase = true)
                    }
                }
                ?.let { return it }
        }
        return saveDir
    }

    private fun findPayloadRoot(folder: File): File? {
        if (!folder.isDirectory) return null
        FitGirlRepackDetector.packRoot(folder)?.let { return it }
        if (File(folder, FitGirlExtractorTool.EXE_NAME).isFile) return folder
        if (File(folder, FitGirlExtractorTool.LEGACY_EXE_NAME).isFile) return folder
        val located = PayloadLocator.locate(folder)
        if (located.kind != PayloadKind.EMPTY) return folder
        return folder.listFiles()
            ?.asSequence()
            ?.filter { it.isDirectory && !it.name.startsWith(".") }
            ?.mapNotNull { child -> findPayloadRoot(child) }
            ?.firstOrNull()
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
        if (ContainerUtils.hasContainer(context, item.appId)) {
            val container = ContainerUtils.getContainer(context, item.appId)
            var dirty = false
            if (!existed && !container.isLoadMods) {
                container.setLoadMods(true)
                dirty = true
            }
            if (container.execArgs.isNullOrBlank()) {
                container.execArgs = GameInstaller.DEFAULT_GAME_EXEC_ARGS
                dirty = true
            }
            if (dirty) container.saveData()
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
                own?.let { folder ->
                    val inspected = GameInstaller.inspect(folder)
                    if (inspected.state == InstallState.READY) {
                        if (game.installState != InstallState.READY.name) {
                            repository.adoptReadyFolder(game.id, inspected)
                        }
                        prepareRuntime(context, folder)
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
        libraryGame: LibraryGame? = null,
        onProgress: (Int) -> Unit,
    ): app.gamenative.install.InstallInspection {
        val folder = resolveInstallFolder(job, libraryGame)
        val available = runCatching { StatFs(folder.absolutePath).availableBytes }.getOrDefault(0L)
        val already = if (password == null) GameInstaller.inspect(folder) else null
        val executed = if (already?.state == InstallState.READY) {
            already
        } else {
            onProgress(0)
            DownloadInstallBridge.execute(
                DownloadInstallBridge.plan(folder, folder, available),
                removeArchives = app.gamenative.download.DownloadPreferences.removeArchivesAfterInstall(context),
                password = password,
                onProgress = onProgress,
                context = context,
            )
        }
        val extracted = if (executed.state == InstallState.AWAITING_SESSION) {
            app.gamenative.install.InnoSetupExtractor.unpackInstaller(
                context,
                File(executed.folder),
                onProgress,
            ) ?: executed
        } else {
            executed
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

    /**
     * Apaga container, arquivos, sessões de download e devolve o jogo ao ponto 0
     * (catálogo / baixar de novo). Jogos só locais saem da biblioteca.
     */
    suspend fun purgeInstall(
        context: Context,
        repository: LibraryRepository,
        game: LibraryGame,
        deleteFiles: Boolean = true,
    ) {
        val folder = game.folder
        val appId = folder?.let { path ->
            runCatching { CustomGameScanner.createLibraryItemFromFolder(path)?.appId }.getOrNull()
        }
        dismissRelatedDownloads(context, game, deleteFiles)
        if (appId != null) {
            runCatching { ContainerUtils.deleteContainer(context, appId) }
                .onFailure { Timber.tag("CerberusInstall").w(it, "Container was not deleted for %s", appId) }
        }
        if (folder != null) {
            GameInstaller.uninstall(File(folder), deleteFiles)
        }
        finishRemoval(repository, game)
    }

    /**
     * Depois do Clear com exclusão de arquivos: remove container e reseta a instalação
     * para o estado inicial de download.
     */
    suspend fun resetInstallsForClearedDownloads(
        context: Context,
        repository: LibraryRepository,
        cleared: List<TorrentJob>,
    ) {
        if (cleared.isEmpty()) return
        val games = repository.all()
        val touched = linkedMapOf<String, LibraryGame>()
        for (job in cleared) {
            val match = games.firstOrNull { matchesDownload(it, job) } ?: continue
            touched[match.id] = match
        }
        val savePaths = cleared.map { File(it.saveDir).path }.toSet()
        for (game in touched.values) {
            val folder = game.folder
            val appId = folder?.let { path ->
                runCatching { CustomGameScanner.createLibraryItemFromFolder(path)?.appId }.getOrNull()
            }
            if (appId != null) {
                runCatching { ContainerUtils.deleteContainer(context, appId) }
                    .onFailure { Timber.tag("CerberusInstall").w(it, "Container was not deleted for %s", appId) }
            }
            if (folder != null) {
                val path = File(folder).path
                // Pasta já coberta pelo dismiss do torrent: só desregistra. Senão (ex.: migrate) apaga.
                GameInstaller.uninstall(File(folder), deleteFiles = path !in savePaths)
            }
            finishRemoval(repository, game)
        }
    }

    private suspend fun finishRemoval(repository: LibraryRepository, game: LibraryGame) {
        val keepsCatalogue = !game.catalogueIdentity.isNullOrBlank() || game.id.startsWith("steam:")
        if (keepsCatalogue) {
            repository.resetInstall(game.id)
        } else {
            repository.remove(game.id, deleteFiles = false)
        }
    }

    private suspend fun dismissRelatedDownloads(context: Context, game: LibraryGame, deleteFiles: Boolean) {
        val jobs = runCatching { TorrentEngine.snapshot(context) }.getOrDefault(emptyList())
        val related = jobs.filter { matchesDownload(game, it) }
        if (related.isEmpty()) return
        val active = related.filter {
            it.state == TorrentState.DOWNLOADING ||
                it.state == TorrentState.QUEUED ||
                it.state == TorrentState.PAUSED
        }
        for (job in active) {
            TorrentService.command(context, TorrentService.ACTION_CANCEL, job.id)
        }
        val rest = related.map { it.id }.toLongArray()
        if (rest.isNotEmpty()) {
            TorrentService.dismiss(context, rest, deleteFiles)
        }
    }

    fun matchesDownload(game: LibraryGame, job: TorrentJob): Boolean {
        val identity = job.catalogueIdentity?.takeIf { it.isNotBlank() }
        if (identity != null && (game.id == identity || game.catalogueIdentity == identity)) return true
        val folder = game.folder ?: return false
        return File(folder).path == File(job.saveDir).path
    }
}
