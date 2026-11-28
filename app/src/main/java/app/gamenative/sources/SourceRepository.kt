package app.gamenative.sources

import android.content.Context
import androidx.room.Room
import androidx.room.migration.Migration
import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase
import app.gamenative.catalogue.CatalogueText
import app.gamenative.sources.db.DownloadSourceEntity
import app.gamenative.sources.db.SourceCandidateEntity
import app.gamenative.sources.db.SourceDatabase
import app.gamenative.sources.db.SourceSelectionEntity
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request

class SourceRepository internal constructor(
    private val database: SourceDatabase,
    private val fetch: suspend (String) -> String = ::fetchDocument,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val dao = database.sourceDao()
    private val locks = ConcurrentHashMap<Long, Mutex>()

    suspend fun add(name: String, location: String? = null, document: String? = null): DownloadSource {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) throw SourceException.InvalidSchema("Source name is empty")
        val id = dao.insertSource(
            DownloadSourceEntity(
                name = trimmed,
                location = location,
                revision = 0,
                updatedAt = clock(),
            ),
        )
        if (document != null) replace(id, document)
        return requireNotNull(dao.source(id)).toModel()
    }

    suspend fun sync(sourceId: Long) {
        val source = dao.source(sourceId) ?: throw SourceException.NotFound(sourceId)
        val location = source.location ?: throw SourceException.InvalidSchema("This source has no URL")
        val body = try {
            fetch(location)
        } catch (io: IOException) {
            throw SourceException.Network(io)
        }
        replace(sourceId, body)
    }

    suspend fun setEnabled(sourceId: Long, enabled: Boolean) {
        if (dao.source(sourceId) == null) throw SourceException.NotFound(sourceId)
        dao.setEnabled(sourceId, enabled)
    }

    suspend fun optionsFor(identity: String): List<SourceCandidate> =
        dao.forIdentity(identity).map { it.toModel() }

    suspend fun replace(
        sourceId: Long,
        document: String,
        catalogueNames: Map<String, String> = emptyMap(),
    ) {
        val parsed = SourceDocumentParser.parse(document)
        lock(sourceId).withLock {
            val current = dao.source(sourceId) ?: throw SourceException.Removed(sourceId)
            val foldedCounts = parsed.groupingBy { CatalogueText.fold(it.title) }.eachCount()
            val revision = current.revision + 1
            val rows = parsed.map { item ->
                val folded = CatalogueText.fold(item.title)
                val duplicated = (foldedCounts[folded] ?: 0) > 1
                val identity = when {
                    item.steamAppId != null -> "steam:${item.steamAppId}"
                    duplicated -> null
                    else -> catalogueNames[folded]
                }
                val ambiguous = identity == null && duplicated
                SourceCandidateEntity(
                    sourceId = sourceId,
                    title = item.title,
                    fileSize = item.fileSize,
                    uploadDate = item.uploadDate,
                    urisJson = json.encodeToString(listSerializer, item.uris),
                    catalogueIdentity = identity,
                    ambiguous = ambiguous,
                    revision = revision,
                )
            }
            database.withTransaction {
                if (dao.source(sourceId) == null) throw SourceException.Removed(sourceId)
                dao.deleteCandidates(sourceId)
                if (rows.isNotEmpty()) dao.insertCandidates(rows)
                dao.touch(sourceId, revision, clock())
            }
        }
    }

    suspend fun remove(sourceId: Long) {
        lock(sourceId).withLock {
            database.withTransaction {
                dao.deletePendingSelections(sourceId)
                dao.deleteCandidates(sourceId)
                dao.deleteSource(sourceId)
            }
        }
    }

    suspend fun sources(): List<DownloadSource> = dao.sources().map { it.toModel() }

    suspend fun candidates(sourceId: Long): List<SourceCandidate> =
        dao.candidates(sourceId).map { it.toModel() }

    suspend fun select(candidateId: Long): SourceSelection {
        val candidate = dao.candidate(candidateId) ?: throw SourceException.NotFound(candidateId)
        val source = dao.source(candidate.sourceId) ?: throw SourceException.Removed(candidate.sourceId)
        val uri = candidate.toModel().uris.first()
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

    companion object {
        private val json = Json
        private val listSerializer = ListSerializer(String.serializer())

        suspend fun fetchDocument(url: String): String = withContext(Dispatchers.IO) {
            val request = Request.Builder().url(url).header("Accept", "application/json").build()
            OkHttpClient().newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                response.body?.string().orEmpty()
            }
        }

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE download_source ADD COLUMN enabled INTEGER NOT NULL DEFAULT 1")
            }
        }

        fun create(context: Context, fetch: suspend (String) -> String = ::fetchDocument): SourceRepository {
            val database = Room.databaseBuilder(context, SourceDatabase::class.java, "cerberus-sources.db")
                .addMigrations(MIGRATION_1_2)
                .build()
            return SourceRepository(database, fetch)
        }
    }
}

private fun DownloadSourceEntity.toModel() = DownloadSource(id, name, location, revision, updatedAt, enabled)

private fun SourceCandidateEntity.toModel() = SourceCandidate(
    id = id,
    sourceId = sourceId,
    title = title,
    fileSize = fileSize,
    uploadDate = uploadDate,
    uris = Json.decodeFromString(ListSerializer(String.serializer()), urisJson),
    catalogueIdentity = catalogueIdentity,
    ambiguous = ambiguous,
    revision = revision,
)

private fun SourceSelectionEntity.toModel() = SourceSelection(
    candidateId, sourceId, sourceName, revision, uri, handedToTorrent,
)
