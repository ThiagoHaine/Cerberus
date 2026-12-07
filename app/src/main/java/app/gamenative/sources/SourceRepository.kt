package app.gamenative.sources

import android.content.Context
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase
import app.gamenative.catalogue.CatalogueText
import app.gamenative.sources.db.DownloadSourceEntity
import app.gamenative.sources.db.SourceCandidateEntity
import app.gamenative.sources.db.SourceDatabase
import app.gamenative.sources.db.SourceImportEntity
import app.gamenative.sources.db.SourceSelectionEntity
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import app.gamenative.sources.db.SourceSteamLink
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

class SourceRepository internal constructor(
    private val database: SourceDatabase,
    private val download: suspend (String, SourceFetchObserver) -> File,
    private val clock: () -> Long = System::currentTimeMillis,
    private val limits: SourceLimits = SourceLimits(),
    private val importScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) {
    private val dao = database.sourceDao()
    private val locks = ConcurrentHashMap<Long, Mutex>()
    private val jobs = ConcurrentHashMap<Long, Job>()
    private val cancelFlags = ConcurrentHashMap<Long, AtomicBoolean>()
    private val progressState = MutableStateFlow<Map<Long, SourceSyncProgress>>(emptyMap())

    val progress: StateFlow<Map<Long, SourceSyncProgress>> = progressState.asStateFlow()

    fun startSync(sourceId: Long) {
        val running = jobs[sourceId]
        if (running?.isActive == true) return
        jobs[sourceId] = importScope.launch {
            try {
                sync(sourceId)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: SourceException) {
                // O estado e a mensagem ficam na fonte. O índice anterior permanece.
            }
        }
    }

    fun startSyncEnabled() {
        importScope.launch {
            sources()
                .filter { it.enabled && !it.location.isNullOrBlank() }
                .forEach { source -> startSync(source.id) }
        }
    }

    fun requestCancel(sourceId: Long) {
        cancelFlags.computeIfAbsent(sourceId) { AtomicBoolean(false) }.set(true)
        jobs[sourceId]?.cancel()
    }

    suspend fun add(name: String, location: String? = null, document: String? = null): DownloadSource = withContext(Dispatchers.IO) {
        val trimmed = name.trim()
        val label = trimmed.ifBlank { "Fonte" }
        val normalized = location?.trim()?.ifBlank { null }
        if (normalized != null) {
            findByLocation(normalized)?.let { return@withContext it }
        }
        val id = dao.insertSource(
            DownloadSourceEntity(
                name = label,
                location = normalized,
                revision = 0,
                updatedAt = clock(),
            ),
        )
        if (document != null) {
            document.byteInputStream(Charsets.UTF_8).use { stream ->
                replaceStream(id, stream, renameFromDocument = true)
            }
        }
        requireNotNull(dao.source(id)).toModel()
    }

    suspend fun addStream(name: String, location: String? = null, document: InputStream): DownloadSource = withContext(Dispatchers.IO) {
        val trimmed = name.trim()
        val label = trimmed.ifBlank { "Fonte" }
        val id = dao.insertSource(
            DownloadSourceEntity(
                name = label,
                location = location?.trim()?.ifBlank { null },
                revision = 0,
                updatedAt = clock(),
            ),
        )
        replaceStream(id, document, renameFromDocument = true)
        requireNotNull(dao.source(id)).toModel()
    }

    suspend fun findByLocation(location: String): DownloadSource? {
        val trimmed = location.trim()
        val direct = dao.sourceByLocation(trimmed) ?: dao.sourceByLocation(trimmed.trimEnd('/'))
        return direct?.toModel()
    }

    suspend fun sync(sourceId: Long) = withContext(Dispatchers.IO) {
        val flag = cancelFlags.computeIfAbsent(sourceId) { AtomicBoolean(false) }
        flag.set(false)
        val source = dao.source(sourceId) ?: throw SourceException.NotFound(sourceId)
        val location = source.location ?: throw SourceException.InvalidSchema("This source has no URL")
        dao.setSync(sourceId, DownloadSource.SYNC_DOWNLOADING, null)
        publish(sourceId, DownloadSource.SYNC_DOWNLOADING, 0L, null, 0, 0)
        val observer = SourceFetchObserver().apply {
            onDownload = { read, total ->
                publish(sourceId, DownloadSource.SYNC_DOWNLOADING, read, total, 0, 0)
            }
        }
        val file = try {
            download(location, observer)
        } catch (cancelled: CancellationException) {
            dao.clearImport(sourceId)
            dao.setSync(sourceId, DownloadSource.SYNC_CANCELLED, null)
            clearProgress(sourceId)
            throw cancelled
        } catch (bounded: BoundedStreamException) {
            fail(sourceId, SourceException.TooLarge(bounded.bytes))
        } catch (schema: SourceException) {
            fail(sourceId, schema)
        } catch (io: IOException) {
            fail(sourceId, SourceException.Network(io))
        }
        try {
            file.inputStream().use { stream ->
                replaceStream(sourceId, stream, renameFromDocument = true, isCancelled = { flag.get() })
            }
        } finally {
            file.delete()
            clearProgress(sourceId)
        }
    }

    suspend fun setEnabled(sourceId: Long, enabled: Boolean) {
        if (dao.source(sourceId) == null) throw SourceException.NotFound(sourceId)
        dao.setEnabled(sourceId, enabled)
    }

    suspend fun optionsFor(identity: String, title: String = ""): List<SourceCandidate> {
        val folded = CatalogueText.fold(title)
        val tokens = CatalogueText.sqlTokens(folded)
        val token0 = tokens.getOrElse(0) { "" }
        val token1 = tokens.getOrElse(1) { "" }
        val token2 = tokens.getOrElse(2) { "" }
        val names = dao.sources().associate { it.id to it.name }
        return SourceCandidatePicker.newestFirst(
            dao.forGame(identity, token0, token1, token2)
                .map { it.toModel(sourceName = names[it.sourceId].orEmpty()) }
                .filter { candidate ->
                    candidate.catalogueIdentity == identity ||
                        (
                            token0.length >= 3 &&
                                // Same fold rules on source title and Steam name (don't≡dont≡don t).
                                CatalogueText.matchesGameTitle(candidate.title, title)
                        )
                },
        )
    }

    suspend fun replace(
        sourceId: Long,
        document: String,
        catalogueNames: Map<String, String> = emptyMap(),
        isCancelled: () -> Boolean = { false },
        renameFromDocument: Boolean = false,
    ) = withContext(Dispatchers.IO) {
        document.byteInputStream(Charsets.UTF_8).use { stream ->
            replaceStream(sourceId, stream, catalogueNames, renameFromDocument, isCancelled)
        }
    }

    suspend fun replace(
        sourceId: Long,
        document: InputStream,
        catalogueNames: Map<String, String> = emptyMap(),
        isCancelled: () -> Boolean = { false },
        renameFromDocument: Boolean = false,
    ) = withContext(Dispatchers.IO) {
        replaceStream(sourceId, document, catalogueNames, renameFromDocument, isCancelled)
    }

    suspend fun indexedCount(sourceId: Long): Int = dao.candidateCount(sourceId)

    private suspend fun replaceStream(
        sourceId: Long,
        document: InputStream,
        catalogueNames: Map<String, String> = emptyMap(),
        renameFromDocument: Boolean,
        isCancelled: () -> Boolean = { cancelFlags[sourceId]?.get() == true },
    ) {
        lock(sourceId).withLock {
            val current = dao.source(sourceId) ?: throw SourceException.Removed(sourceId)
            dao.clearImport(sourceId)
            dao.setSync(sourceId, DownloadSource.SYNC_PROCESSING, null)
            val batch = ArrayList<SourceImportEntity>(limits.batchSize)
            var indexing = false
            try {
                val parsed = SourceDocumentParser.parse(
                    input = document,
                    limits = limits,
                    isCancelled = isCancelled,
                    onProgress = { bytes, accepted ->
                        val phase = if (indexing) DownloadSource.SYNC_INDEXING else DownloadSource.SYNC_PROCESSING
                        publish(sourceId, phase, bytes, null, accepted, 0)
                    },
                    onRecord = { record ->
                        val steamLinked = record.steamAppId != null
                        val identity = when {
                            steamLinked -> "steam:${record.steamAppId}"
                            else -> catalogueNames[record.titleFold]
                        }
                        batch += SourceImportEntity(
                            sourceId = sourceId,
                            title = record.title,
                            titleFold = record.titleFold,
                            fileSize = record.fileSize,
                            uploadDate = record.uploadDate,
                            urisJson = json.encodeToString(listSerializer, record.uris),
                            uriKey = record.uriKey,
                            catalogueIdentity = identity,
                            steamLinked = steamLinked,
                            ambiguous = false,
                        )
                        if (batch.size >= limits.batchSize) {
                            if (!indexing) {
                                indexing = true
                                dao.setSync(sourceId, DownloadSource.SYNC_INDEXING, null)
                            }
                            flush(batch)
                        }
                    },
                )
                if (batch.isNotEmpty()) flush(batch)
                if (parsed.seen > 0 && parsed.accepted == 0) {
                    throw SourceException.NoTorrents(parsed.seen)
                }
                dao.setSync(sourceId, DownloadSource.SYNC_INDEXING, null)
                dao.dedupeImport(sourceId)
                val folds = dao.duplicateFolds(sourceId)
                folds.chunked(200).forEach { chunk ->
                    if (chunk.isNotEmpty()) dao.markAmbiguous(sourceId, chunk)
                }
                val count = dao.importCount(sourceId)
                if (parsed.seen > 0 && count == 0) {
                    throw SourceException.NoTorrents(parsed.seen)
                }
                val revision = current.revision + 1
                database.withTransaction {
                    if (dao.source(sourceId) == null) throw SourceException.Removed(sourceId)
                    dao.deleteCandidates(sourceId)
                    if (count > 0) dao.promoteImport(sourceId, revision)
                    dao.clearImport(sourceId)
                    dao.finish(sourceId, revision, clock(), count, parsed.skipped)
                    val documentName = parsed.documentName
                    if (renameFromDocument && !documentName.isNullOrBlank()) {
                        dao.rename(sourceId, documentName)
                    }
                }
                clearProgress(sourceId)
            } catch (cancelled: CancellationException) {
                dao.clearImport(sourceId)
                dao.setSync(sourceId, DownloadSource.SYNC_CANCELLED, null)
                clearProgress(sourceId)
                throw cancelled
            } catch (failure: SourceException) {
                dao.clearImport(sourceId)
                dao.setSync(sourceId, DownloadSource.SYNC_FAILED, failure.code)
                clearProgress(sourceId)
                throw failure
            } catch (failure: Exception) {
                dao.clearImport(sourceId)
                dao.setSync(sourceId, DownloadSource.SYNC_FAILED, "INVALID")
                clearProgress(sourceId)
                throw SourceException.InvalidSchema(failure.message ?: "Source document is not JSON")
            }
        }
    }

    private suspend fun flush(batch: MutableList<SourceImportEntity>) {
        if (batch.isEmpty()) return
        val copy = batch.toList()
        batch.clear()
        dao.insertImports(copy)
    }

    private suspend fun fail(sourceId: Long, error: SourceException): Nothing {
        dao.clearImport(sourceId)
        dao.setSync(sourceId, DownloadSource.SYNC_FAILED, error.code)
        clearProgress(sourceId)
        throw error
    }

    suspend fun remove(sourceId: Long) {
        requestCancel(sourceId)
        lock(sourceId).withLock {
            database.withTransaction {
                dao.clearImport(sourceId)
                dao.deletePendingSelections(sourceId)
                dao.deleteCandidates(sourceId)
                dao.deleteSource(sourceId)
            }
            clearProgress(sourceId)
        }
    }

    suspend fun sources(): List<DownloadSource> = dao.sources().map { it.toModel() }

    fun observe(): Flow<List<DownloadSource>> = dao.observeSources().map { rows -> rows.map { it.toModel() } }

    /** Entradas com AppID da Steam, sem associação ambígua, só de fontes ativas. */
    suspend fun steamLinks(sourceIds: Set<Long>): List<SourceSteamLink> {
        if (sourceIds.isEmpty()) return emptyList()
        return dao.steamLinks(sourceIds.toList())
    }

    suspend fun steamLinkCounts(): Map<Long, Int> = dao.steamLinkCounts().associate { it.sourceId to it.games }

    suspend fun candidates(sourceId: Long): List<SourceCandidate> {
        val name = dao.source(sourceId)?.name.orEmpty()
        return dao.candidates(sourceId).map { it.toModel(sourceName = name) }
    }

    suspend fun select(candidateId: Long): SourceSelection {
        val candidate = dao.candidate(candidateId) ?: throw SourceException.NotFound(candidateId)
        val source = dao.source(candidate.sourceId) ?: throw SourceException.Removed(candidate.sourceId)
        val uri = candidate.toModel(sourceName = source.name).uris.first()
        val selection = SourceSelectionEntity(
            candidateId = candidate.id,
            sourceId = source.id,
            sourceName = source.name,
            revision = candidate.revision,
            uri = uri,
            handedToTorrent = false,
        )
        dao.insertSelection(selection)
        return selection.toModel()
    }

    suspend fun markHandedToTorrent(candidateId: Long) {
        if (dao.selection(candidateId) == null) throw SourceException.NotFound(candidateId)
        dao.markHanded(candidateId)
    }

    private fun lock(sourceId: Long) = locks.computeIfAbsent(sourceId) { Mutex() }

    private fun publish(
        sourceId: Long,
        phase: String,
        bytesRead: Long,
        bytesTotal: Long?,
        accepted: Int,
        skipped: Int,
    ) {
        progressState.update { current ->
            current + (sourceId to SourceSyncProgress(sourceId, phase, bytesRead, bytesTotal, accepted, skipped))
        }
    }

    private fun clearProgress(sourceId: Long) {
        progressState.update { current -> current - sourceId }
    }

    companion object {
        private val json = Json
        private val listSerializer = ListSerializer(String.serializer())

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE download_source ADD COLUMN enabled INTEGER NOT NULL DEFAULT 1")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE download_source ADD COLUMN indexedCount INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE download_source ADD COLUMN lastSkipped INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE download_source ADD COLUMN lastError TEXT")
                db.execSQL("ALTER TABLE download_source ADD COLUMN syncState TEXT NOT NULL DEFAULT 'IDLE'")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS source_import (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        sourceId INTEGER NOT NULL,
                        title TEXT NOT NULL,
                        titleFold TEXT NOT NULL,
                        fileSize TEXT,
                        uploadDate TEXT,
                        urisJson TEXT NOT NULL,
                        uriKey TEXT NOT NULL,
                        catalogueIdentity TEXT,
                        steamLinked INTEGER NOT NULL,
                        ambiguous INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_source_import_sourceId ON source_import(sourceId)")
                db.execSQL(
                    """
                    UPDATE download_source
                    SET indexedCount = (
                        SELECT COUNT(*) FROM source_candidate WHERE source_candidate.sourceId = download_source.id
                    )
                    """.trimIndent(),
                )
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE source_candidate ADD COLUMN titleFold TEXT NOT NULL DEFAULT ''")
                db.execSQL("UPDATE source_candidate SET titleFold = lower(title) WHERE titleFold = ''")
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE INDEX IF NOT EXISTS index_source_candidate_sourceId ON source_candidate(sourceId)")
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_source_candidate_catalogueIdentity ON source_candidate(catalogueIdentity)",
                )
            }
        }

        private val OPEN_CALLBACK = object : RoomDatabase.Callback() {
            override fun onOpen(db: SupportSQLiteDatabase) {
                db.execSQL("DELETE FROM source_import")
                db.execSQL(
                    """
                    UPDATE download_source
                    SET syncState = 'FAILED', lastError = 'INTERRUPTED'
                    WHERE syncState IN ('DOWNLOADING', 'PROCESSING', 'INDEXING')
                    """.trimIndent(),
                )
            }
        }

        @Volatile private var instance: SourceRepository? = null

        fun create(context: Context): SourceRepository {
            instance?.let { return it }
            return synchronized(this) {
                instance ?: build(context.applicationContext).also { instance = it }
            }
        }

        private fun build(context: Context): SourceRepository {
            val database = Room.databaseBuilder(context, SourceDatabase::class.java, "cerberus-sources.db")
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
                .addCallback(OPEN_CALLBACK)
                .build()
            val cacheDir = File(context.cacheDir, "cerberus-sources")
            return SourceRepository(
                database = database,
                download = { url, observer ->
                    SourceDownloader.download(url, cacheDir, observer = observer)
                },
            )
        }
    }
}

private fun DownloadSourceEntity.toModel() = DownloadSource(
    id = id,
    name = name,
    location = location,
    revision = revision,
    updatedAt = updatedAt,
    enabled = enabled,
    indexedCount = indexedCount,
    lastSkipped = lastSkipped,
    lastError = lastError,
    syncState = syncState,
)

private fun SourceCandidateEntity.toModel(sourceName: String = "") = SourceCandidate(
    id = id,
    sourceId = sourceId,
    title = title,
    fileSize = fileSize,
    uploadDate = uploadDate,
    uris = Json.decodeFromString(ListSerializer(String.serializer()), urisJson),
    catalogueIdentity = catalogueIdentity,
    ambiguous = ambiguous,
    revision = revision,
    sourceName = sourceName,
)

private fun SourceSelectionEntity.toModel() = SourceSelection(
    candidateId, sourceId, sourceName, revision, uri, handedToTorrent,
)
