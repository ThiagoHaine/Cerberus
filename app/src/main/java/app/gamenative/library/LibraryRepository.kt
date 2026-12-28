package app.gamenative.library

import android.content.Context
import androidx.room.Room
import app.gamenative.install.DownloadInstallBridge
import app.gamenative.install.FitGirlExtractor
import app.gamenative.install.FitGirlExtractorTool
import app.gamenative.install.GameInstaller
import app.gamenative.install.InstalledFolder
import app.gamenative.install.InstallInspection
import app.gamenative.install.InstallState
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class LibraryRepository internal constructor(
    private val dao: LibraryDao,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val uninstall: (File, Boolean) -> Unit = { folder, deleteFiles -> GameInstaller.uninstall(folder, deleteFiles) },
) {
    fun observe(): Flow<List<LibraryGame>> = dao.observe().map { rows -> rows.map { it.toModel() } }

    suspend fun addFolder(folder: File, title: String, catalogueIdentity: String? = null, coverUrl: String? = null): LibraryGame {
        val inspection = GameInstaller.inspect(folder)
        val game = LibraryGame(
            id = catalogueIdentity ?: "local:${folder.absolutePath}",
            title = title,
            catalogueIdentity = catalogueIdentity,
            folder = folder.absolutePath,
            executable = inspection.executable,
            workingDirectory = inspection.workingDirectory,
            launchArgs = inspection.launchArgs,
            favorite = false,
            playTimeSeconds = 0,
            lastPlayedAt = null,
            installState = inspection.state.name,
            sessionStartedAt = null,
            lastHeartbeatAt = null,
            coverUrl = coverUrl,
        )
        save(dao.get(game.id)?.toModel(), game)
        return game
    }

    suspend fun recordInstall(
        title: String,
        catalogueIdentity: String?,
        inspection: InstallInspection,
        coverUrl: String? = null,
    ): LibraryGame {
        val id = catalogueIdentity ?: "local:${inspection.folder}"
        val existing = dao.get(id)?.toModel()
        val game = LibraryGame(
            id = id,
            title = title.ifBlank { existing?.title ?: File(inspection.folder).name },
            catalogueIdentity = catalogueIdentity ?: existing?.catalogueIdentity,
            folder = inspection.folder,
            executable = inspection.executable,
            workingDirectory = inspection.workingDirectory,
            launchArgs = inspection.launchArgs,
            favorite = existing?.favorite ?: false,
            playTimeSeconds = existing?.playTimeSeconds ?: 0,
            lastPlayedAt = existing?.lastPlayedAt,
            installState = inspection.state.name,
            sessionStartedAt = existing?.sessionStartedAt,
            lastHeartbeatAt = existing?.lastHeartbeatAt,
            coverUrl = coverUrl ?: existing?.coverUrl,
            runtimeProfile = existing?.runtimeProfile ?: "",
        )
        save(existing, game)
        return game
    }

    suspend fun find(id: String): LibraryGame? = dao.get(id)?.toModel()

    suspend fun all(): List<LibraryGame> = dao.all().map { it.toModel() }

    /**
     * Newer Steam titles no longer publish the unhashed library_600x900 URL.
     * The hashed header from the public appdetails cache is what Explore already shows.
     */
    suspend fun refreshCatalogueArt(context: Context) {
        val catalogue = app.gamenative.catalogue.CatalogueRepository.get(context)
        dao.all().forEach { row ->
            val appId = GameLauncherPolicy.steamAppId(row.catalogueIdentity, row.id)?.toInt() ?: return@forEach
            val current = row.toModel()
            if (!current.coverUrl.isNullOrBlank() && current.coverUrl.contains("/apps/$appId/") &&
                current.coverUrl.substringAfter("/apps/$appId/").contains('/')
            ) {
                return@forEach
            }
            val details = runCatching { catalogue.details(appId) }.getOrNull() ?: return@forEach
            val cover = details.headerUrl?.takeIf { it.isNotBlank() } ?: details.capsuleUrl?.takeIf { it.isNotBlank() }
                ?: return@forEach
            if (cover == current.coverUrl) return@forEach
            save(current, current.copy(coverUrl = cover, title = details.name.ifBlank { current.title }))
        }
    }

    suspend fun refreshFromDisk() {
        dao.all().filter { it.folder != null }.forEach { row ->
            val folder = File(row.folder!!)
            if (!folder.isDirectory) return@forEach
            val prepared = when {
                app.gamenative.install.ExtractCompletion.readOverride(folder) ==
                    app.gamenative.install.ExtractCompletion.AWAITING -> null
                FitGirlExtractor.isFitGirl(folder) ||
                    File(folder, FitGirlExtractorTool.EXE_NAME).isFile ||
                    FitGirlExtractor.hasStaging(folder) ->
                    FitGirlExtractor.finalizeIfNeeded(folder)
                app.gamenative.install.FreeArcExtractor.isSession(folder) ||
                    app.gamenative.install.FreeArcRepackDetector.matches(folder) ->
                    app.gamenative.install.FreeArcExtractor.finalizeIfNeeded(folder)
                else -> null
            }
            val inspection = app.gamenative.install.ExtractCompletion.apply(folder, null)
                ?: prepared
                ?: GameInstaller.inspect(folder)
            val current = row.toModel()
            if (current.installState == InstallState.READY.name && inspection.state == InstallState.FAILED) return@forEach
            if (inspection.state.name == current.installState && inspection.executable == current.executable) return@forEach
            save(
                current,
                current.copy(
                    folder = inspection.folder,
                    installState = inspection.state.name,
                    executable = inspection.executable,
                    workingDirectory = inspection.workingDirectory,
                    launchArgs = inspection.launchArgs,
                ),
            )
        }
    }

    suspend fun adoptReadyFolder(id: String, inspection: InstallInspection): LibraryGame? {
        val current = dao.get(id)?.toModel() ?: return null
        val game = current.copy(
            folder = inspection.folder,
            executable = inspection.executable,
            workingDirectory = inspection.workingDirectory,
            launchArgs = inspection.launchArgs,
            installState = inspection.state.name,
        )
        save(current, game)
        return game
    }

    suspend fun moveFolder(id: String, folder: String) {
        dao.upsert(require(id).copy(folder = folder).toEntity())
    }

    suspend fun reconcileInterrupted() {
        dao.all().filter { row ->
            row.folder != null && (
                row.installState == InstallState.INSTALLING.name ||
                    // FitGirl unpack may leave AWAITING/INSTALLING until staging is promoted.
                    (
                        row.installState == InstallState.AWAITING_SESSION.name &&
                            (
                                FitGirlExtractor.isFitGirl(File(row.folder!!)) ||
                                    File(row.folder, FitGirlExtractorTool.EXE_NAME).isFile ||
                                    FitGirlExtractor.hasStaging(File(row.folder))
                                )
                        )
                )
        }.forEach { row ->
            val folder = File(row.folder!!)
            val inspection = DownloadInstallBridge.reconcile(folder)
            val current = row.toModel()
            save(
                current,
                current.copy(
                    installState = inspection.state.name,
                    executable = inspection.executable,
                    workingDirectory = inspection.workingDirectory,
                    launchArgs = inspection.launchArgs,
                    folder = inspection.folder,
                ),
            )
        }
    }

    suspend fun resetRuntimeProfile(id: String) {
        val current = require(id)
        current.folder?.let { RuntimeProfile.writeRestore(File(it)) }
        dao.upsert(current.copy(runtimeProfile = "mode=restore-default").toEntity())
    }

    suspend fun addCatalogue(identity: String, title: String, coverUrl: String?): LibraryGame {
        val existing = dao.get(identity)?.toModel()
        val game = (existing ?: LibraryGame(
            id = identity,
            title = title,
            catalogueIdentity = identity,
            folder = null,
            executable = null,
            workingDirectory = "",
            launchArgs = "",
            favorite = false,
            playTimeSeconds = 0,
            lastPlayedAt = null,
            installState = "CATALOGUE",
            sessionStartedAt = null,
            lastHeartbeatAt = null,
            coverUrl = coverUrl,
        )).copy(title = title, coverUrl = coverUrl ?: existing?.coverUrl)
        dao.upsert(game.toEntity())
        return game
    }

    suspend fun chooseExecutable(id: String, executable: String, workingDirectory: String = "", launchArgs: String = ""): LibraryGame {
        val current = require(id)
        val folder = File(current.folder ?: error("No folder"))
        val inspection = GameInstaller.choose(folder, executable, workingDirectory, launchArgs)
        val updated = current.copy(
            executable = inspection.executable,
            workingDirectory = inspection.workingDirectory,
            launchArgs = inspection.launchArgs,
            installState = inspection.state.name,
        )
        save(current, updated)
        return updated
    }

    suspend fun setFavorite(id: String, favorite: Boolean) {
        dao.upsert(require(id).copy(favorite = favorite).toEntity())
    }

    suspend fun startSession(id: String) {
        val current = require(id)
        if (current.sessionStartedAt != null) return
        val now = clock()
        dao.upsert(current.copy(sessionStartedAt = now, lastHeartbeatAt = now, lastPlayedAt = now).toEntity())
    }

    suspend fun heartbeat(id: String) {
        val current = require(id)
        if (current.sessionStartedAt == null) return
        dao.upsert(current.copy(lastHeartbeatAt = clock()).toEntity())
    }

    suspend fun endSession(id: String) {
        val current = require(id)
        dao.upsert(closeSession(current, clock()).toEntity())
    }

    /** Promote FitGirl staging / refresh install state after the Wine guest closes. */
    suspend fun finalizeFitGirlAfterSession(id: String) {
        settleAfterGuest(null, id)
    }

    /**
     * Re-reads the folder after the guest closes and adopts the container executable
     * when the player already pointed the runtime at the game.
     */
    suspend fun settleAfterGuest(context: android.content.Context?, id: String): LibraryGame? {
        val current = dao.get(id)?.toModel() ?: return null
        val recorded = current.folder?.let { File(it) }?.takeIf { it.isDirectory }
        val folder = if (context != null) {
            InstalledFolder.resolve(context, current.title, recorded) ?: recorded
        } else {
            recorded
        } ?: return null
        if (!folder.isDirectory) return null
        val located = if (folder.absolutePath == current.folder) {
            current
        } else {
            current.copy(folder = folder.absolutePath).also { dao.upsert(it.toEntity()) }
        }
        val official = if (context != null && app.gamenative.install.ExtractCompletion.wantsOfficialName(folder)) {
            officialLaunchExecutable(context, located.catalogueIdentity)
        } else {
            null
        }
        val settled = if (context != null) {
            GameInstaller.settleAfterGuest(context, folder, official)
        } else if (
            FitGirlExtractor.isFitGirl(folder) ||
            File(folder, FitGirlExtractorTool.EXE_NAME).isFile ||
            FitGirlExtractor.hasStaging(folder)
        ) {
            FitGirlExtractor.finalizeIfNeeded(folder)
        } else {
            GameInstaller.inspect(folder)
        }
        val manualAwaiting = app.gamenative.install.ExtractCompletion.readOverride(folder) ==
            app.gamenative.install.ExtractCompletion.AWAITING
        if (!manualAwaiting &&
            located.installState == InstallState.READY.name &&
            settled.state != InstallState.READY &&
            located.executable != null &&
            File(folder, located.executable.replace('/', File.separatorChar)).isFile
        ) {
            return located
        }
        if (settled.state.name == located.installState &&
            settled.executable == located.executable &&
            settled.folder == located.folder
        ) {
            return located
        }
        return recordInstall(located.title, located.catalogueIdentity, settled, located.coverUrl)
    }

    suspend fun settleOutstanding(context: android.content.Context) {
        dao.all().map { it.toModel() }.forEach { game ->
            if (game.installState.isBlank() || game.installState == "CATALOGUE") return@forEach
            val folder = game.folder?.let { File(it) }?.takeIf { it.isDirectory }
            val containerExe = folder?.let { GameInstaller.peekContainerExecutable(context, it) }
                .orEmpty()
                .replace('\\', '/')
            val containerChanged = GameInstaller.isExplicitLaunchTarget(containerExe) &&
                !containerExe.equals(game.executable, ignoreCase = true)
            val unfinished = game.installState != InstallState.READY.name
            val recordedMissing = !game.folder.isNullOrBlank() && folder == null
            if (!containerChanged && !unfinished && !recordedMissing) return@forEach
            settleAfterGuest(context, game.id)
        }
    }

    suspend fun setManualInstallState(context: android.content.Context, id: String, installed: Boolean) {
        val current = dao.get(id)?.toModel() ?: return
        if (current.installState.isBlank() || current.installState == "CATALOGUE") return
        val recorded = current.folder?.let { File(it) }?.takeIf { it.isDirectory }
        val folder = InstalledFolder.resolve(context, current.title, recorded) ?: recorded ?: return
        if (!folder.isDirectory) return
        if (installed) {
            app.gamenative.install.ExtractCompletion.writeOverride(
                folder,
                app.gamenative.install.ExtractCompletion.INSTALLED,
            )
        } else {
            app.gamenative.install.ExtractCompletion.writeOverride(
                folder,
                app.gamenative.install.ExtractCompletion.AWAITING,
            )
        }
        settleAfterGuest(context, id)
    }

    private suspend fun officialLaunchExecutable(context: android.content.Context, catalogueIdentity: String?): String? {
        val appId = catalogueIdentity?.removePrefix("steam:")?.toLongOrNull() ?: return null
        val info = runCatching {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                app.gamenative.download.SteamAppInfoProvider.create(context).info(appId)
            }
        }.getOrNull()
        return info?.primaryWindowsLaunch()?.executable
    }

    suspend fun adoptContainerSelection(context: android.content.Context, folder: File) {
        if (!folder.isDirectory) return
        val canonical = runCatching { folder.canonicalFile }.getOrDefault(folder)
        val game = dao.all().map { it.toModel() }.firstOrNull { row ->
            val path = row.folder ?: return@firstOrNull false
            runCatching { File(path).canonicalFile }.getOrNull() == canonical
        } ?: return
        settleAfterGuest(context, game.id)
    }

    suspend fun finishOpenSessions() {
        val now = clock()
        dao.all().filter { it.sessionStartedAt != null }.forEach { row ->
            val game = row.toModel()
            val stale = now - (game.lastHeartbeatAt ?: 0L) > STALE_HEARTBEAT_MS
            val closed = if (stale) closeSession(game, now) else closeSession(game.copy(lastHeartbeatAt = now), now)
            dao.upsert(closed.toEntity())
        }
    }

    suspend fun markMissingIfNeeded(id: String) {
        val current = require(id)
        val folder = current.folder ?: return
        val executable = current.executable
        val present = executable != null && File(folder, executable.replace('/', File.separatorChar)).isFile
        if (!present && current.installState == InstallState.READY.name) {
            dao.upsert(current.copy(installState = "MISSING").toEntity())
        }
    }

    suspend fun remove(id: String, deleteFiles: Boolean) {
        val current = dao.get(id)?.toModel() ?: return
        current.folder?.let { uninstall(File(it), deleteFiles) }
        dao.delete(id)
        runCatching { onRemoved?.invoke(id) }
    }

    /**
     * Volta o jogo ao estado inicial de catálogo: sem pasta, executável ou instalação.
     * Favorito e tempo de jogo permanecem. A limpeza de arquivos/container fica a cargo do chamador.
     */
    suspend fun resetInstall(id: String) {
        val current = dao.get(id)?.toModel() ?: return
        val catalogue = current.catalogueIdentity ?: current.id.takeIf { it.startsWith("steam:") }
        if (catalogue == null) {
            dao.delete(id)
            runCatching { onRemoved?.invoke(id) }
            return
        }
        dao.upsert(
            current.copy(
                folder = null,
                executable = null,
                workingDirectory = "",
                launchArgs = "",
                installState = "CATALOGUE",
                runtimeProfile = "",
                sessionStartedAt = null,
                lastHeartbeatAt = null,
            ).toEntity(),
        )
        runCatching { onRemoved?.invoke(id) }
    }

    private fun closeSession(game: LibraryGame, now: Long): LibraryGame {
        val started = game.sessionStartedAt ?: return game
        val heartbeat = game.lastHeartbeatAt ?: started
        val elapsed = ((heartbeat - started).coerceAtLeast(0L) / 1000L).coerceAtMost(MAX_SESSION_SECONDS)
        return game.copy(
            playTimeSeconds = game.playTimeSeconds + elapsed,
            lastPlayedAt = heartbeat,
            sessionStartedAt = null,
            lastHeartbeatAt = null,
        )
    }

    private suspend fun require(id: String) = dao.get(id)?.toModel() ?: error("Missing library game $id")

    private suspend fun save(previous: LibraryGame?, next: LibraryGame) {
        dao.upsert(next.toEntity())
        if (!GameLauncherPolicy.shouldAutoPin(
                previousState = previous?.installState,
                newState = next.installState,
                hasExecutable = !next.executable.isNullOrBlank(),
                suppressed = false,
                pinEnabled = false,
            )
        ) {
            return
        }
        runCatching { onEnteredReady?.invoke(next) }
    }

    companion object {
        const val MAX_SESSION_SECONDS = 6L * 60L * 60L
        private const val STALE_HEARTBEAT_MS = 120_000L
        private val heartbeatScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private var heartbeat: Job? = null

        @Volatile
        private var watchedId: String? = null

        @Volatile
        var onEnteredReady: (suspend (LibraryGame) -> Unit)? = null

        @Volatile
        var onRemoved: (suspend (String) -> Unit)? = null

        fun playingLibraryId(): String? = watchedId

        fun watch(context: Context, id: String) {
            heartbeat?.cancel()
            watchedId = id
            val repository = create(context)
            heartbeat = heartbeatScope.launch {
                while (isActive) {
                    delay(30_000)
                    repository.heartbeat(id)
                }
            }
        }

        fun stopWatching() {
            heartbeat?.cancel()
        }

        suspend fun endWatched(context: Context) {
            stopWatching()
            val id = watchedId
            watchedId = null
            val repository = create(context)
            if (id != null) repository.endSession(id)
            runCatching { repository.settleOutstanding(context) }
                .onFailure { android.util.Log.w("Cerberus", "Install state was not refreshed", it) }
        }

        /**
         * Settles the install that was running in the Wine guest and returns the
         * tool's own failure text. Null when no guest was being watched, so the
         * shell leaves whatever notice is already on screen. An empty message
         * means the guest returned without a tool error.
         */
        suspend fun consumeGuestClose(context: Context): GuestClose? {
            val id = watchedId ?: return null
            watchedId = null
            stopWatching()
            val repository = create(context)
            runCatching { repository.endSession(id) }
            val game = runCatching { repository.settleAfterGuest(context, id) }.getOrNull()
            val folder = game?.folder?.let { File(it) }?.takeIf { it.isDirectory }
                ?: return GuestClose(null)
            if (game.installState == InstallState.READY.name) return GuestClose(null)
            val notice = DownloadInstallBridge.guestFailureNotice(folder)
            return GuestClose(
                DownloadInstallBridge.guestCloseMessage(
                    game.installState,
                    game.executable,
                    notice,
                    context.getString(app.gamenative.R.string.cerberus_unpack_stopped),
                ),
            )
        }

        fun create(context: Context): LibraryRepository {
            val database = Room.databaseBuilder(context, LibraryDatabase::class.java, "cerberus-library.db")
                .addMigrations(LibraryDatabase.MIGRATION_1_2)
                .build()
            return LibraryRepository(database.libraryDao())
        }
    }
}

/** Result of a Wine guest that the shell was watching. [message] is null when it did not fail. */
data class GuestClose(val message: String?)

data class LibraryGame(
    val id: String,
    val title: String,
    val catalogueIdentity: String?,
    val folder: String?,
    val executable: String?,
    val workingDirectory: String,
    val launchArgs: String,
    val favorite: Boolean,
    val playTimeSeconds: Long,
    val lastPlayedAt: Long?,
    val installState: String,
    val sessionStartedAt: Long?,
    val lastHeartbeatAt: Long?,
    val coverUrl: String?,
    val runtimeProfile: String = "",
)

private fun LibraryGameEntity.toModel() = LibraryGame(
    id, title, catalogueIdentity, folder, executable, workingDirectory, launchArgs, favorite,
    playTimeSeconds, lastPlayedAt, installState, sessionStartedAt, lastHeartbeatAt, coverUrl, runtimeProfile,
)

private fun LibraryGame.toEntity() = LibraryGameEntity(
    id, title, catalogueIdentity, folder, executable, workingDirectory, launchArgs, favorite,
    playTimeSeconds, lastPlayedAt, installState, sessionStartedAt, lastHeartbeatAt, coverUrl, runtimeProfile,
)
