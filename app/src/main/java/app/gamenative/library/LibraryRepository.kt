package app.gamenative.library

import android.content.Context
import androidx.room.Room
import app.gamenative.install.GameInstaller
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
        dao.upsert(game.toEntity())
        return game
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
        dao.upsert(updated.toEntity())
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

    companion object {
        const val MAX_SESSION_SECONDS = 6L * 60L * 60L
        private const val STALE_HEARTBEAT_MS = 120_000L
        private val heartbeatScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private var heartbeat: Job? = null

        fun watch(context: Context, id: String) {
            heartbeat?.cancel()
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

        fun create(context: Context): LibraryRepository {
            val database = Room.databaseBuilder(context, LibraryDatabase::class.java, "cerberus-library.db").build()
            return LibraryRepository(database.libraryDao())
        }
    }
}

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
)

private fun LibraryGameEntity.toModel() = LibraryGame(
    id, title, catalogueIdentity, folder, executable, workingDirectory, launchArgs, favorite,
    playTimeSeconds, lastPlayedAt, installState, sessionStartedAt, lastHeartbeatAt, coverUrl,
)

private fun LibraryGame.toEntity() = LibraryGameEntity(
    id, title, catalogueIdentity, folder, executable, workingDirectory, launchArgs, favorite,
    playTimeSeconds, lastPlayedAt, installState, sessionStartedAt, lastHeartbeatAt, coverUrl,
)
