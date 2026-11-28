package app.gamenative.sources.db

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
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
)

@Entity(tableName = "source_candidate")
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

    @Query("SELECT * FROM download_source ORDER BY name COLLATE NOCASE")
    suspend fun sources(): List<DownloadSourceEntity>

    @Query("UPDATE download_source SET enabled = :enabled WHERE id = :id")
    suspend fun setEnabled(id: Long, enabled: Boolean)

    @Query(
        """
        SELECT source_candidate.* FROM source_candidate
        INNER JOIN download_source ON download_source.id = source_candidate.sourceId
        WHERE source_candidate.catalogueIdentity = :identity AND download_source.enabled = 1
        ORDER BY source_candidate.title COLLATE NOCASE
        """,
    )
    suspend fun forIdentity(identity: String): List<SourceCandidateEntity>

    @Query("DELETE FROM download_source WHERE id = :id")
    suspend fun deleteSource(id: Long)

    @Query("DELETE FROM source_candidate WHERE sourceId = :sourceId")
    suspend fun deleteCandidates(sourceId: Long)

    @Insert
    suspend fun insertCandidates(rows: List<SourceCandidateEntity>)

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
}

@Database(
    entities = [DownloadSourceEntity::class, SourceCandidateEntity::class, SourceSelectionEntity::class],
    version = 2,
    exportSchema = false,
)
abstract class SourceDatabase : RoomDatabase() {
    abstract fun sourceDao(): SourceDao
}
