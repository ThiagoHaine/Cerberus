package app.gamenative.sources.db

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Upsert

@Entity(tableName = "download_source")
data class DownloadSourceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val location: String?,
    val revision: Long,
    val updatedAt: Long,
    val enabled: Boolean = true,
    val indexedCount: Int = 0,
    val lastSkipped: Int = 0,
    val lastError: String? = null,
    val syncState: String = "IDLE",
)

data class SourceSteamLink(
    val catalogueIdentity: String,
    val sourceId: Long,
    val title: String,
    val fileSize: String?,
    val uploadDate: String?,
)

data class SourceSteamCount(
    val sourceId: Long,
    val games: Int,
)

@Entity(
    tableName = "source_candidate",
    indices = [
        Index("sourceId"),
        Index("catalogueIdentity"),
    ],
)
data class SourceCandidateEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sourceId: Long,
    val title: String,
    val fileSize: String?,
    val uploadDate: String?,
    val urisJson: String,
    val catalogueIdentity: String?,
    val ambiguous: Boolean,
    val revision: Long,
    val titleFold: String = "",
)

/**
 * Linhas de uma importação ainda não publicada. O índice visível só muda
 * quando a troca final confirma o lote inteiro.
 */
@Entity(
    tableName = "source_import",
    indices = [Index("sourceId")],
)
data class SourceImportEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sourceId: Long,
    val title: String,
    val titleFold: String,
    val fileSize: String?,
    val uploadDate: String?,
    val urisJson: String,
    val uriKey: String,
    val catalogueIdentity: String?,
    val steamLinked: Boolean,
    val ambiguous: Boolean,
)

@Entity(tableName = "source_selection")
data class SourceSelectionEntity(
    @PrimaryKey val candidateId: Long,
    val sourceId: Long,
    val sourceName: String,
    val revision: Long,
    val uri: String,
    val handedToTorrent: Boolean,
)

@Dao
interface SourceDao {
    @Insert
    suspend fun insertSource(entity: DownloadSourceEntity): Long

    @Query("SELECT * FROM download_source WHERE id = :id")
    suspend fun source(id: Long): DownloadSourceEntity?

    @Query("SELECT * FROM download_source WHERE location = :location LIMIT 1")
    suspend fun sourceByLocation(location: String): DownloadSourceEntity?

    @Query("SELECT * FROM download_source ORDER BY name COLLATE NOCASE")
    suspend fun sources(): List<DownloadSourceEntity>

    @Query("UPDATE download_source SET enabled = :enabled WHERE id = :id")
    suspend fun setEnabled(id: Long, enabled: Boolean)

    @Query("UPDATE download_source SET name = :name WHERE id = :id")
    suspend fun rename(id: Long, name: String)

    @Query("UPDATE download_source SET syncState = :state, lastError = :error WHERE id = :id")
    suspend fun setSync(id: Long, state: String, error: String?)

    @Query(
        """
        UPDATE download_source
        SET revision = :revision, updatedAt = :updatedAt, indexedCount = :indexedCount,
            lastSkipped = :lastSkipped, lastError = NULL, syncState = 'IDLE'
        WHERE id = :id
        """,
    )
    suspend fun finish(id: Long, revision: Long, updatedAt: Long, indexedCount: Int, lastSkipped: Int)

    @Query(
        """
        SELECT source_candidate.* FROM source_candidate
        INNER JOIN download_source ON download_source.id = source_candidate.sourceId
        WHERE source_candidate.catalogueIdentity = :identity AND download_source.enabled = 1
        ORDER BY source_candidate.title COLLATE NOCASE
        """,
    )
    suspend fun forIdentity(identity: String): List<SourceCandidateEntity>

    /**
     * [token0], [token1] and [token2] are the first folded tokens of the Steam name
     * ([CatalogueText.sqlTokens]). Each must occur in titleFold or the raw title after
     * apostrophes and spaces are removed. They are not glued together, so a colon in
     * "Skul: The Hero Slayer" still matches tokens skul / the / hero. Empty tokens are
     * ignored. [SourceRepository.optionsFor] then applies [CatalogueText.matchesGameTitle],
     * so short titles like "raft"/"peak" do not keep "minecraft"/"peaks".
     */
    @Query(
        """
        SELECT source_candidate.* FROM source_candidate
        INNER JOIN download_source ON download_source.id = source_candidate.sourceId
        WHERE download_source.enabled = 1
        AND (
            source_candidate.catalogueIdentity = :identity
            OR (
                length(:token0) >= 3
                AND (
                    (
                        instr(replace(replace(replace(ifnull(source_candidate.titleFold, ''), char(39), ''), char(8217), ''), ' ', ''), :token0) > 0
                        AND (:token1 = '' OR instr(replace(replace(replace(ifnull(source_candidate.titleFold, ''), char(39), ''), char(8217), ''), ' ', ''), :token1) > 0)
                        AND (:token2 = '' OR instr(replace(replace(replace(ifnull(source_candidate.titleFold, ''), char(39), ''), char(8217), ''), ' ', ''), :token2) > 0)
                    )
                    OR (
                        instr(replace(replace(replace(lower(ifnull(source_candidate.title, '')), char(39), ''), char(8217), ''), ' ', ''), :token0) > 0
                        AND (:token1 = '' OR instr(replace(replace(replace(lower(ifnull(source_candidate.title, '')), char(39), ''), char(8217), ''), ' ', ''), :token1) > 0)
                        AND (:token2 = '' OR instr(replace(replace(replace(lower(ifnull(source_candidate.title, '')), char(39), ''), char(8217), ''), ' ', ''), :token2) > 0)
                    )
                )
            )
        )
        ORDER BY source_candidate.title COLLATE NOCASE
        """,
    )
    suspend fun forGame(identity: String, token0: String, token1: String, token2: String): List<SourceCandidateEntity>

    @Query("DELETE FROM download_source WHERE id = :id")
    suspend fun deleteSource(id: Long)

    @Query("DELETE FROM source_candidate WHERE sourceId = :sourceId")
    suspend fun deleteCandidates(sourceId: Long)

    @Insert
    suspend fun insertCandidates(rows: List<SourceCandidateEntity>)

    @Insert
    suspend fun insertImports(rows: List<SourceImportEntity>)

    @Query("DELETE FROM source_import WHERE sourceId = :sourceId")
    suspend fun clearImport(sourceId: Long)

    @Query(
        """
        DELETE FROM source_import WHERE sourceId = :sourceId AND id NOT IN (
            SELECT MIN(id) FROM source_import WHERE sourceId = :sourceId GROUP BY uriKey
        )
        """,
    )
    suspend fun dedupeImport(sourceId: Long)

    @Query(
        """
        SELECT titleFold FROM source_import
        WHERE sourceId = :sourceId
        GROUP BY titleFold
        HAVING COUNT(*) > 1
        """,
    )
    suspend fun duplicateFolds(sourceId: Long): List<String>

    @Query(
        """
        UPDATE source_import
        SET ambiguous = 1, catalogueIdentity = NULL
        WHERE sourceId = :sourceId AND steamLinked = 0 AND titleFold IN (:folds)
        """,
    )
    suspend fun markAmbiguous(sourceId: Long, folds: List<String>)

    @Query("SELECT COUNT(*) FROM source_import WHERE sourceId = :sourceId")
    suspend fun importCount(sourceId: Long): Int

    @Query(
        """
        INSERT INTO source_candidate (
            sourceId, title, fileSize, uploadDate, urisJson, catalogueIdentity, ambiguous, revision, titleFold
        )
        SELECT sourceId, title, fileSize, uploadDate, urisJson, catalogueIdentity, ambiguous, :revision, titleFold
        FROM source_import WHERE sourceId = :sourceId
        """,
    )
    suspend fun promoteImport(sourceId: Long, revision: Long)

    @Query("SELECT * FROM source_candidate WHERE sourceId = :sourceId ORDER BY title COLLATE NOCASE")
    suspend fun candidates(sourceId: Long): List<SourceCandidateEntity>

    @Query("SELECT * FROM source_candidate WHERE id = :id")
    suspend fun candidate(id: Long): SourceCandidateEntity?

    @Query("UPDATE download_source SET revision = :revision, updatedAt = :updatedAt WHERE id = :id")
    suspend fun touch(id: Long, revision: Long, updatedAt: Long)

    @Upsert
    suspend fun insertSelection(entity: SourceSelectionEntity)

    @Query("UPDATE source_selection SET handedToTorrent = 1 WHERE candidateId = :candidateId")
    suspend fun markHanded(candidateId: Long)

    @Query("SELECT * FROM source_selection WHERE candidateId = :candidateId")
    suspend fun selection(candidateId: Long): SourceSelectionEntity?

    @Query("DELETE FROM source_selection WHERE sourceId = :sourceId AND handedToTorrent = 0")
    suspend fun deletePendingSelections(sourceId: Long)

    @Query("SELECT COUNT(*) FROM source_candidate WHERE sourceId = :sourceId")
    suspend fun candidateCount(sourceId: Long): Int

    @Query("SELECT * FROM download_source ORDER BY name COLLATE NOCASE")
    fun observeSources(): kotlinx.coroutines.flow.Flow<List<DownloadSourceEntity>>

    @Query(
        """
        SELECT source_candidate.catalogueIdentity AS catalogueIdentity,
               source_candidate.sourceId AS sourceId,
               source_candidate.title AS title,
               source_candidate.fileSize AS fileSize,
               source_candidate.uploadDate AS uploadDate
        FROM source_candidate
        INNER JOIN download_source ON download_source.id = source_candidate.sourceId
        WHERE download_source.enabled = 1
          AND source_candidate.ambiguous = 0
          AND source_candidate.catalogueIdentity LIKE 'steam:%'
          AND source_candidate.sourceId IN (:sourceIds)
        """,
    )
    suspend fun steamLinks(sourceIds: List<Long>): List<SourceSteamLink>

    @Query(
        """
        SELECT source_candidate.sourceId AS sourceId,
               COUNT(DISTINCT source_candidate.catalogueIdentity) AS games
        FROM source_candidate
        WHERE source_candidate.ambiguous = 0
          AND source_candidate.catalogueIdentity LIKE 'steam:%'
        GROUP BY source_candidate.sourceId
        """,
    )
    suspend fun steamLinkCounts(): List<SourceSteamCount>
}

@Database(
    entities = [
        DownloadSourceEntity::class,
        SourceCandidateEntity::class,
        SourceImportEntity::class,
        SourceSelectionEntity::class,
    ],
    version = 5,
    exportSchema = false,
)
abstract class SourceDatabase : RoomDatabase() {
    abstract fun sourceDao(): SourceDao
}
