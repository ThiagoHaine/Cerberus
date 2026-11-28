package app.gamenative.utils

import android.content.Context
import app.gamenative.PrefManager
import app.gamenative.R
import app.gamenative.data.GameSource
import app.gamenative.data.LibraryItem
import app.gamenative.inputcontrols.ControlProfileService
import com.winlator.core.FileUtils
import com.winlator.xenvironment.ImageFs
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import timber.log.Timber

object ContainerStorageManager {
    enum class Status {
        READY,
        NO_CONTAINER,
        GAME_FILES_MISSING,
        ORPHANED,
        UNREADABLE,
    }

    enum class MoveTarget {
        INTERNAL,
        EXTERNAL,
    }

    enum class StorageLocation {
        INTERNAL,
        EXTERNAL,
        UNKNOWN,
    }

    data class VolumeInfo(
        val label: String,
        val freeBytes: Long,
        val totalBytes: Long,
    )

    suspend fun getInternalVolumeInfo(context: Context): VolumeInfo? = withContext(Dispatchers.IO) {
        try {
            VolumeInfo(
                label = context.getString(R.string.storage_internal),
                freeBytes = StorageUtils.getAvailableSpace(context.dataDir.path),
                totalBytes = StorageUtils.getTotalSpace(context.dataDir.path),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Failed to query internal storage volume info")
            null
        }
    }

    suspend fun getExternalVolumeInfo(context: Context): VolumeInfo? = withContext(Dispatchers.IO) {
        if (!PrefManager.useExternalStorage) return@withContext null
        val externalPath = PrefManager.externalStoragePath
        if (externalPath.isBlank() || !File(externalPath).isDirectory) return@withContext null

        try {
            VolumeInfo(
                label = context.getString(R.string.storage_external),
                freeBytes = StorageUtils.getAvailableSpace(externalPath),
                totalBytes = StorageUtils.getTotalSpace(externalPath),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Failed to query external storage volume info")
            null
        }
    }

    data class Entry(
        val containerId: String,
        val displayName: String,
        val gameSource: GameSource? = null,
        val appId: String? = null,
        val iconUrl: String = "",
        val containerSizeBytes: Long,
        val gameInstallSizeBytes: Long? = null,
        val status: Status,
        val installPath: String? = null,
        val canUninstallGame: Boolean = false,
        val hasContainer: Boolean = true,
        // html5 only: html5 never uses the wine distribution dirs, while wine containers would need them
        // restored on the next launch.
        val canReclaimWineStorage: Boolean = false,
    ) {
        val combinedSizeBytes: Long?
            get() = when {
                gameInstallSizeBytes != null -> gameInstallSizeBytes + containerSizeBytes
                hasContainer -> containerSizeBytes
                else -> null
            }
    }

    private data class ResolvedGame(
        val name: String?,
        val installPath: String? = null,
        val iconUrl: String = "",
        val known: Boolean,
    )

    private data class InstalledGame(
        val appId: String,
        val displayName: String,
        val gameSource: GameSource,
        val installPath: String,
        val iconUrl: String = "",
        val installSizeBytes: Long? = null,
    )

    suspend fun loadEntries(context: Context): List<Entry> = withContext(Dispatchers.IO) {
        val homeDir = File(ImageFs.find(context).rootDir, "home")
        val prefix = "${ImageFs.USER}-"
        val dirs = homeDir.listFiles()
            ?.filter { it.isDirectory && it.name.startsWith(prefix) }
            .orEmpty()
        val installedGames = loadInstalledGames(context)
        val claimedInstallPaths = installedGames.values
            .mapNotNull { it.installPath?.let(::normalizePath) }
            .toSet()

        Timber.tag("ContainerStorageManager").i(
            "Scanning storage inventory in %s (%d container dirs, %d installed games)",
            homeDir.absolutePath,
            dirs.size,
            installedGames.size,
        )

        val containerEntries = dirs.map { dir ->
            buildContainerEntry(context, dir, prefix, installedGames, claimedInstallPaths)
        }
        val coveredInstalledIds = containerEntries
            .mapTo(mutableSetOf()) { normalizeContainerId(it.containerId) }

        val installedOnlyEntries = installedGames.values
            .filterNot { coveredInstalledIds.contains(it.appId) }
            .map { installedGame -> buildInstalledOnlyEntry(installedGame) }

        val entries = attachGameSizeToFirstRowPerInstallPath(containerEntries + installedOnlyEntries)
            .sortedWith(compareByDescending<Entry> { it.combinedSizeBytes ?: 0L }.thenBy { it.displayName.lowercase() })

        Timber.tag("ContainerStorageManager").i(
            "Loaded %d storage entries (%d ready, %d no container, %d missing files, %d orphaned, %d unreadable)",
            entries.size,
            entries.count { it.status == Status.READY },
            entries.count { it.status == Status.NO_CONTAINER },
            entries.count { it.status == Status.GAME_FILES_MISSING },
            entries.count { it.status == Status.ORPHANED },
            entries.count { it.status == Status.UNREADABLE },
        )

        entries
    }

    fun isExternalStorageConfigured(): Boolean {
        return PrefManager.useExternalStorage &&
            PrefManager.externalStoragePath.isNotBlank() &&
            File(PrefManager.externalStoragePath).exists()
    }

    fun getStorageLocation(context: Context, entry: Entry): StorageLocation {
        val installPath = entry.installPath ?: return StorageLocation.UNKNOWN
        val gameSource = entry.gameSource ?: detectGameSource(normalizeContainerId(entry.containerId)) ?: return StorageLocation.UNKNOWN
        return getStorageLocation(context, gameSource, installPath)
    }

    fun canMoveToExternal(context: Context, entry: Entry): Boolean {
        return canMoveGame(entry) &&
            isExternalStorageConfigured() &&
            getStorageLocation(context, entry) == StorageLocation.INTERNAL
    }

    fun canMoveToInternal(context: Context, entry: Entry): Boolean {
        return canMoveGame(entry) &&
            getStorageLocation(context, entry) == StorageLocation.EXTERNAL
    }

    suspend fun moveGame(
        context: Context,
        entry: Entry,
        target: MoveTarget,
        onProgressUpdate: (currentFile: String, fileProgress: Float, movedFiles: Int, totalFiles: Int) -> Unit,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val normalizedContainerId = normalizeContainerId(entry.containerId)
        val gameSource = entry.gameSource ?: detectGameSource(normalizedContainerId)
            ?: return@withContext Result.failure(IllegalArgumentException("Unknown game source"))

        if (!canMoveGame(entry)) {
            return@withContext Result.failure(IllegalArgumentException("This game cannot be moved"))
        }
        if (target == MoveTarget.EXTERNAL && !isExternalStorageConfigured()) {
            return@withContext Result.failure(IllegalStateException("External storage is not enabled"))
        }

        val sourceDir = File(entry.installPath.orEmpty())
        if (!sourceDir.exists() || !sourceDir.isDirectory) {
            return@withContext Result.failure(IllegalArgumentException("Game install folder does not exist"))
        }

        val currentLocation = getStorageLocation(context, gameSource, sourceDir.absolutePath)
        when (target) {
            MoveTarget.EXTERNAL -> if (currentLocation != StorageLocation.INTERNAL) {
                return@withContext Result.failure(IllegalStateException("Game is not stored internally"))
            }

            MoveTarget.INTERNAL -> if (currentLocation != StorageLocation.EXTERNAL) {
                return@withContext Result.failure(IllegalStateException("Game is not stored externally"))
            }
        }

        val targetRoot = resolveTargetInstallRoot(context, gameSource, target)
            ?: return@withContext Result.failure(IllegalArgumentException("Unsupported game source"))
        val targetDir = File(targetRoot, sourceDir.name)

        if (samePath(sourceDir, targetDir)) {
            return@withContext Result.success(Unit)
        }
        if (targetDir.exists()) {
            return@withContext Result.failure(
                IllegalStateException("Destination already exists: ${targetDir.absolutePath}"),
            )
        }

        if (gameSource != GameSource.CUSTOM_GAME) {
            return@withContext Result.failure(
                UnsupportedOperationException("This build only manages a local Windows game"),
            )
        }

        val moveResult = StorageUtils.moveDirectory(
            sourceDir = sourceDir.absolutePath,
            targetDir = targetDir.absolutePath,
            onProgressUpdate = onProgressUpdate,
        )
        if (moveResult.isFailure) {
            return@withContext moveResult
        }

        Timber.tag("ContainerStorageManager").i(
            "Moved game %s successfully to %s",
            entry.containerId,
            targetDir.absolutePath,
        )

        Result.success(Unit)
    }

    suspend fun removeContainer(context: Context, containerId: String): Boolean = withContext(Dispatchers.IO) {
        val homeDir = File(ImageFs.find(context).rootDir, "home")
        val containerDir = File(homeDir, "${ImageFs.USER}-$containerId")
        if (!containerDir.exists()) {
            Timber.tag("ContainerStorageManager").w("Remove requested for missing container: %s", containerId)
            return@withContext false
        }

        Timber.tag("ContainerStorageManager").i(
            "Removing container %s at %s (exists=%s)",
            containerId,
            containerDir.absolutePath,
            containerDir.exists(),
        )

        // this path bypasses ContainerUtils.deleteContainer, so repeat its html5 cleanup here. MUST run
        // before the container dir and JSON dir go: the runtime and profileId are read from them.
        val runtime = readConfig(File(containerDir, ".container"))?.optString("runtime")
        if (runtime == com.winlator.container.Container.RUNTIME_WEBVIEW) {
            ContainerUtils.deleteHtml5Leftovers(context, normalizeContainerId(containerId))
        }

        val deleted = try {
            FileUtils.delete(containerDir)
        } catch (e: Exception) {
            Timber.tag("ContainerStorageManager").e(e, "Failed to delete container directory: %s", containerId)
            false
        }

        if (deleted) {
            relinkActiveSymlinkIfNeeded(homeDir, containerDir)
            runCatching { ControlProfileService.deleteWorkingProfilesForContainer(context, containerId) }
                .onFailure { Timber.tag("ContainerStorageManager").w(it, "Unable to remove control profiles for %s", containerId) }
            Timber.tag("ContainerStorageManager").i("Removed container %s successfully", containerId)
        } else {
            Timber.tag("ContainerStorageManager").w("Container removal reported failure for %s", containerId)
        }

        deleted
    }

    // wipes drive_c's wine distribution dirs (~1-1.5GB), which ImageFsInstaller restores on the next first
    // boot. user data (drive_c/users, ProgramData, Steam/userdata) is preserved. returns bytes reclaimed.
    suspend fun reclaimWineStorage(context: Context, containerId: String): Result<Long> = withContext(Dispatchers.IO) {
        val normalizedId = normalizeContainerId(containerId)
        val homeDir = File(ImageFs.find(context).rootDir, "home")
        val containerDir = File(homeDir, "${ImageFs.USER}-$normalizedId")
        val runtime = com.winlator.container.Container.normalizeRuntime(
            readConfig(File(containerDir, ".container"))?.optString("runtime"),
        )
        if (runtime != com.winlator.container.Container.RUNTIME_WEBVIEW) {
            Timber.tag("ContainerStorageManager").w("Reclaim refused for %s — not a webview container", normalizedId)
            return@withContext Result.success(0L)
        }
        val driveC = File(containerDir, ".wine/drive_c")
        if (!driveC.exists() || !driveC.isDirectory) {
            Timber.tag("ContainerStorageManager").i(
                "Reclaim skipped for %s — drive_c absent (wine prefix never initialized)",
                normalizedId,
            )
            return@withContext Result.success(0L)
        }

        val targets = listOf("windows", "Program Files", "Program Files (x86)")
            .map { File(driveC, it) }
            .filter { it.exists() && it.isDirectory }

        if (targets.isEmpty()) {
            Timber.tag("ContainerStorageManager").i(
                "Reclaim no-op for %s — nothing to reclaim",
                normalizedId,
            )
            return@withContext Result.success(0L)
        }

        var totalBytes = 0L
        for (target in targets) {
            // Steam/userdata is Steam Cloud's local-save cache; wiping it risks data loss if cloud is stale.
            val preserveUserdata = target.name == "Program Files (x86)" &&
                File(target, "Steam/userdata").isDirectory
            val bytes = if (preserveUserdata) {
                deleteExceptSteamUserdata(target)
            } else {
                val s = runCatching { StorageUtils.getFolderSize(target.absolutePath) }.getOrDefault(0L)
                val deleted = runCatching { FileUtils.delete(target) }
                    .onFailure {
                        Timber.tag("ContainerStorageManager").w(it, "Failed to delete %s", target.absolutePath)
                    }
                    .getOrDefault(false)
                if (deleted) s else 0L
            }
            if (bytes > 0L) {
                totalBytes += bytes
                Timber.tag("ContainerStorageManager").i(
                    "Reclaimed %s from %s",
                    StorageUtils.formatBinarySize(bytes),
                    target.absolutePath,
                )
            }
        }

        // makes the next wine launch a first boot, so ImageFsInstaller restores the dirs we just wiped.
        runCatching {
            val container = ContainerUtils.getContainer(context, normalizedId)
            container.putExtra("appVersion", null)
            container.saveData()
        }.onFailure {
            Timber.tag("ContainerStorageManager").w(
                it,
                "Failed to clear appVersion for %s — next launch will skip imagefs restore, container will be unbootable",
                normalizedId,
            )
        }

        Timber.tag("ContainerStorageManager").i(
            "Reclaimed total %s from %s wine prefix",
            StorageUtils.formatBinarySize(totalBytes),
            normalizedId,
        )
        Result.success(totalBytes)
    }

    suspend fun uninstallGameAndContainer(context: Context, entry: Entry): Result<Unit> = withContext(Dispatchers.IO) {
        val normalizedContainerId = normalizeContainerId(entry.containerId)
        val gameSource = detectGameSource(normalizedContainerId)
            ?: return@withContext Result.failure(IllegalArgumentException("Unknown game source"))
        val gameId = extractGameId(normalizedContainerId)
            ?: return@withContext Result.failure(IllegalArgumentException("Invalid container id"))

        Timber.tag("ContainerStorageManager").i(
            "Uninstalling game+container for %s (source=%s, gameId=%d, displayName=%s, hasContainer=%s)",
            entry.containerId,
            gameSource,
            gameId,
            entry.displayName,
            entry.hasContainer,
        )

        try {
            val result = if (gameSource == GameSource.CUSTOM_GAME) {
                if (entry.hasContainer) removeContainer(context, entry.containerId)
                val folder = entry.installPath
                if (!folder.isNullOrBlank()) {
                    val manual = PrefManager.customGameManualFolders.toMutableSet()
                    if (manual.remove(folder)) PrefManager.customGameManualFolders = manual
                    CustomGameScanner.invalidateCache()
                }
                Result.success(Unit)
            } else {
                Result.failure(UnsupportedOperationException("This build only manages a local Windows game"))
            }

            if (result.isSuccess) {
                Timber.tag("ContainerStorageManager").i("Uninstall game+container succeeded for %s", entry.containerId)
            } else {
                Timber.tag("ContainerStorageManager").w(
                    "Uninstall game+container failed for %s: %s",
                    entry.containerId,
                    result.exceptionOrNull()?.message,
                )
            }

            result
        } catch (e: Exception) {
            Timber.tag("ContainerStorageManager").e(e, "Failed to uninstall game and container: %s", entry.containerId)
            Result.failure(e)
        }
    }

    private suspend fun loadInstalledGames(context: Context): Map<String, InstalledGame> {
        val installedGames = linkedMapOf<String, InstalledGame>()
        runCatching {
            CustomGameScanner.scanAsLibraryItems(query = "")
                .mapNotNull { item ->
                    val folderPath = CustomGameScanner.getFolderPathFromAppId(item.appId) ?: return@mapNotNull null
                    val folder = File(folderPath)
                    if (!folder.exists() || !folder.isDirectory) return@mapNotNull null
                    InstalledGame(
                        appId = item.appId,
                        displayName = item.name.ifBlank { folder.name },
                        gameSource = GameSource.CUSTOM_GAME,
                        installPath = folder.absolutePath,
                        iconUrl = item.clientIconUrl,
                    )
                }
        }.onSuccess { games ->
            games.forEach { installedGames[it.appId] = it }
        }.onFailure { err ->
            Timber.tag("ContainerStorageManager").w(err, "Failed to load installed Custom games")
        }
        return installedGames
    }

    private suspend fun buildContainerEntry(
        context: Context,
        dir: File,
        prefix: String,
        installedGames: Map<String, InstalledGame>,
        claimedInstallPaths: Set<String>,
    ): Entry {
        val containerId = dir.name.removePrefix(prefix)
        val normalizedContainerId = normalizeContainerId(containerId)
        val installedGame = installedGames[normalizedContainerId]
        val gameSource = installedGame?.gameSource ?: detectGameSource(normalizedContainerId)
        val containerSizeBytes = getContainerDirectorySize(dir.toPath())
        val configFile = File(dir, ".container")

        val config = readConfig(configFile)
        if (config == null) {
            return Entry(
                containerId = containerId,
                displayName = installedGame?.displayName ?: containerId,
                gameSource = gameSource,
                appId = installedGame?.appId ?: normalizedContainerId.takeIf { gameSource != null },
                iconUrl = installedGame?.iconUrl.orEmpty(),
                containerSizeBytes = containerSizeBytes,
                gameInstallSizeBytes = resolveInstallSizeBytes(installedGame?.installSizeBytes),
                status = Status.UNREADABLE,
                installPath = installedGame?.installPath,
                canUninstallGame = installedGame != null && installedGame.gameSource != GameSource.CUSTOM_GAME,
                hasContainer = true,
            )
        }

        val resolved = installedGame?.toResolvedGame() ?: run {
            val gameId = extractGameId(normalizedContainerId)
            if (gameSource != null && gameId != null) {
                resolveGame(context, gameSource, gameId, normalizedContainerId)
            } else {
                null
            }
        }

        val installPath = resolved?.installPath?.takeIf { it.isNotBlank() }
        val installPathOwnedByOtherApp = installedGame == null &&
            installPath != null &&
            normalizePath(installPath) in claimedInstallPaths
        val displayName = installedGame?.displayName?.takeIf { it.isNotBlank() }
            ?: resolved?.name?.takeIf { it.isNotBlank() }
            ?: config.optString("name", "").takeIf { it.isNotBlank() }
            ?: containerId

        val status = when {
            installedGame != null -> Status.READY
            installPathOwnedByOtherApp -> Status.ORPHANED
            resolved == null || !resolved.known -> Status.ORPHANED
            installPath.isNullOrBlank() -> Status.GAME_FILES_MISSING
            !File(installPath).exists() -> Status.GAME_FILES_MISSING
            else -> Status.READY
        }

        val gameInstallSizeBytes = if (status == Status.READY) {
            resolveInstallSizeBytes(installedGame?.installSizeBytes)
        } else {
            null
        }

        val runtime = config.optString("runtime", com.winlator.container.Container.RUNTIME_WINE)
        val isWebviewRuntime = runtime.equals(com.winlator.container.Container.RUNTIME_WEBVIEW, ignoreCase = true)
        val canReclaimWineStorage = isWebviewRuntime && hasReclaimableWineDirs(dir)

        return Entry(
            containerId = containerId,
            displayName = displayName,
            gameSource = gameSource,
            appId = installedGame?.appId ?: normalizedContainerId.takeIf { gameSource != null },
            iconUrl = installedGame?.iconUrl ?: resolved?.iconUrl.orEmpty(),
            containerSizeBytes = containerSizeBytes,
            gameInstallSizeBytes = gameInstallSizeBytes,
            status = status,
            installPath = installPath,
            canUninstallGame = (status == Status.READY || status == Status.GAME_FILES_MISSING) &&
                gameSource != null && gameSource != GameSource.CUSTOM_GAME,
            hasContainer = true,
            canReclaimWineStorage = canReclaimWineStorage,
        )
    }

    /**
     * Duplicate containers (`GOG_123(1)`) and products sharing one install directory each
     * resolve to the same game bytes. Keep the size on one row per install path, preferring
     * the container whose id has no duplicate suffix, so rows add up to the summary total.
     */
    internal fun attachGameSizeToFirstRowPerInstallPath(entries: List<Entry>): List<Entry> {
        val ownerIndexes = entries.withIndex()
            .filter { (_, entry) -> entry.gameInstallSizeBytes != null && !entry.installPath.isNullOrBlank() }
            .groupBy { (_, entry) -> normalizePath(entry.installPath!!) }
            .values
            .map { group ->
                group.firstOrNull { (_, entry) -> entry.containerId == normalizeContainerId(entry.containerId) } ?: group.first()
            }
            .mapTo(mutableSetOf()) { it.index }

        return entries.mapIndexed { index, entry ->
            if (entry.gameInstallSizeBytes == null || entry.installPath.isNullOrBlank() || index in ownerIndexes) {
                entry
            } else {
                entry.copy(gameInstallSizeBytes = null)
            }
        }
    }

    private suspend fun deleteExceptSteamUserdata(pfx86: File): Long {
        var freed = 0L
        val children = pfx86.listFiles() ?: return 0L
        for (child in children) {
            if (child.name == "Steam") continue
            val s = runCatching { StorageUtils.getFolderSize(child.absolutePath) }.getOrDefault(0L)
            val ok = runCatching { FileUtils.delete(child) }
                .onFailure { Timber.tag("ContainerStorageManager").w(it, "Failed to delete %s", child.absolutePath) }
                .getOrDefault(false)
            if (ok) freed += s
        }
        val steam = File(pfx86, "Steam").takeIf { it.isDirectory } ?: return freed
        val steamChildren = steam.listFiles() ?: return freed
        for (child in steamChildren) {
            if (child.name == "userdata") continue
            val s = runCatching { StorageUtils.getFolderSize(child.absolutePath) }.getOrDefault(0L)
            val ok = runCatching { FileUtils.delete(child) }
                .onFailure { Timber.tag("ContainerStorageManager").w(it, "Failed to delete %s", child.absolutePath) }
                .getOrDefault(false)
            if (ok) freed += s
        }
        return freed
    }

    // Program Files (x86)/ is recreated by Steam Cloud writing Steam/userdata, so it only counts when
    // something OTHER than Steam/userdata is inside.
    private fun hasReclaimableWineDirs(containerDir: File): Boolean {
        val driveC = File(containerDir, ".wine/drive_c")
        if (!driveC.isDirectory) return false
        if (File(driveC, "windows").isDirectory) return true
        if (File(driveC, "Program Files").isDirectory) return true
        val pfx86 = File(driveC, "Program Files (x86)")
        if (!pfx86.isDirectory) return false
        val children = pfx86.listFiles() ?: return false
        if (children.any { it.name != "Steam" }) return true
        val steam = File(pfx86, "Steam").takeIf { it.isDirectory } ?: return false
        val steamChildren = steam.listFiles() ?: return false
        return steamChildren.any { it.name != "userdata" }
    }

    private fun buildInstalledOnlyEntry(
        installedGame: InstalledGame,
    ): Entry {
        return Entry(
            containerId = installedGame.appId,
            displayName = installedGame.displayName,
            gameSource = installedGame.gameSource,
            appId = installedGame.appId,
            iconUrl = installedGame.iconUrl,
            containerSizeBytes = 0L,
            gameInstallSizeBytes = resolveInstallSizeBytes(installedGame.installSizeBytes),
            status = Status.NO_CONTAINER,
            installPath = installedGame.installPath,
            canUninstallGame = installedGame.gameSource != GameSource.CUSTOM_GAME,
            hasContainer = false,
        )
    }

    private fun canMoveGame(entry: Entry): Boolean {
        return (entry.status == Status.READY || entry.status == Status.NO_CONTAINER) &&
            entry.gameSource != null &&
            entry.gameSource != GameSource.CUSTOM_GAME &&
            !entry.installPath.isNullOrBlank()
    }

    private fun resolveTargetInstallRoot(context: Context, gameSource: GameSource, target: MoveTarget): String? = null

    fun isOnExternalStorage(context: Context, gameSource: GameSource, installPath: String): Boolean =
        runCatching { getStorageLocation(context, gameSource, installPath) == StorageLocation.EXTERNAL }
            .getOrDefault(false)

    fun getStorageLocation(context: Context, gameSource: GameSource, installPath: String): StorageLocation {
        val normalizedPath = normalizePath(installPath)
        val internalRoot = context.filesDir.absolutePath
        if (isPathWithin(normalizedPath, internalRoot)) return StorageLocation.INTERNAL
        val external = PrefManager.externalStoragePath
        if (external.isNotBlank() && isPathWithin(normalizedPath, external)) return StorageLocation.EXTERNAL
        return StorageLocation.UNKNOWN
    }

    private fun inferExternalInstallRoot(gameSource: GameSource, installPath: String): String? {
        val expectedRootSegments = when (gameSource) {
            GameSource.STEAM -> listOf("Steam", "steamapps", "common")
            GameSource.GOG -> listOf("GOG", "games", "common")
            GameSource.EPIC -> listOf("Epic", "games")
            GameSource.AMAZON -> listOf("Amazon", "games")
            GameSource.CUSTOM_GAME -> emptyList()
            else -> listOf(gameSource.name, "games")
        }
        if (expectedRootSegments.isEmpty()) return null

        val candidateRoot = File(installPath).parentFile?.path?.let(::normalizePath) ?: return null
        return candidateRoot.takeIf { pathEndsWithSegments(it, expectedRootSegments) }
    }

    private fun pathEndsWithSegments(path: String, expectedSegments: List<String>): Boolean {
        val normalizedPath = runCatching { Paths.get(path) }.getOrNull() ?: return false
        if (normalizedPath.nameCount < expectedSegments.size) return false

        return expectedSegments.indices.all { index ->
            normalizedPath.getName(normalizedPath.nameCount - expectedSegments.size + index).toString() == expectedSegments[index]
        }
    }

    private fun samePath(first: File, second: File): Boolean {
        return normalizePath(first.path) == normalizePath(second.path)
    }

    private fun isPathWithin(path: String, root: String): Boolean {
        if (root.isBlank()) return false
        val normalizedRoot = normalizePath(root)
        return path == normalizedRoot || path.startsWith(normalizedRoot + File.separator)
    }

    private fun normalizePath(path: String): String {
        return runCatching { File(path).canonicalPath }.getOrElse { File(path).absolutePath }
    }

    private fun InstalledGame.toResolvedGame(): ResolvedGame = ResolvedGame(
        name = displayName,
        installPath = installPath,
        iconUrl = iconUrl,
        known = true,
    )

    private fun resolveInstallSizeBytes(persistedSize: Long?): Long? {
        return persistedSize?.takeIf { it > 0L }
    }

    private fun getDirectorySizeIfPresent(path: String): Long? {
        val dir = File(path)
        if (!dir.exists() || !dir.isDirectory) return null
        return getContainerDirectorySize(dir.toPath()).takeIf { it > 0L }
    }

    private fun readConfig(configFile: File): JSONObject? {
        if (!configFile.exists() || !configFile.isFile) return null
        return try {
            val content = configFile.readText().trim()
            if (content.isEmpty()) null else JSONObject(content)
        } catch (e: Exception) {
            Timber.tag("ContainerStorageManager").w(e, "Failed to read config: ${configFile.absolutePath}")
            null
        }
    }

    internal fun getContainerDirectorySize(root: Path): Long = StorageUtils.directorySizeOnDisk(root)

    internal fun normalizeContainerId(containerId: String): String = containerId.substringBefore("(")

    internal fun detectGameSource(containerId: String): GameSource? = GameSource.fromContainerId(containerId)

    internal fun extractGameId(containerId: String): Int? = containerId.substringAfterLast('_').toIntOrNull()

    private fun resolveGame(
        context: Context,
        gameSource: GameSource,
        gameId: Int,
        normalizedContainerId: String,
    ): ResolvedGame {
        if (gameSource != GameSource.CUSTOM_GAME) {
            return ResolvedGame(name = null, known = false)
        }
        val folderPath = CustomGameScanner.getFolderPathFromAppId(normalizedContainerId)
        return ResolvedGame(
            name = folderPath?.let { File(it).name },
            installPath = folderPath,
            iconUrl = if (folderPath != null) {
                LibraryItem(appId = normalizedContainerId, gameSource = GameSource.CUSTOM_GAME).clientIconUrl
            } else {
                ""
            },
            known = folderPath != null,
        )
    }

    private fun relinkActiveSymlinkIfNeeded(homeDir: File, deletedContainerDir: File) {
        val activeLink = File(homeDir, ImageFs.USER)
        val pointsToDeleted = runCatching {
            activeLink.exists() && activeLink.canonicalFile == deletedContainerDir.canonicalFile
        }.getOrDefault(false)

        if (!pointsToDeleted) return

        runCatching {
            activeLink.delete()
            homeDir.listFiles()
                ?.firstOrNull { it.isDirectory && it.name.startsWith("${ImageFs.USER}-") }
                ?.let { fallback ->
                    FileUtils.symlink("./${fallback.name}", activeLink.path)
                }
        }.onFailure {
            Timber.tag("ContainerStorageManager").w(it, "Failed to relink active container symlink")
        }
    }
}
