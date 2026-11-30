package app.gamenative.torrent.db

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Upsert
import app.gamenative.torrent.TorrentJob
import app.gamenative.torrent.TorrentState

@Entity(tableName = "torrent_job")
data class TorrentJobEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val infoHash: String,
    val name: String,
    val uri: String,
    val saveDir: String,
    val resumePath: String,
    val state: String,
    val totalBytes: Long,
    val downloadedBytes: Long,
    val downloadRate: Int,
    val uploadRate: Int,
    val peers: Int,
    val ignoredFiles: String,
    val catalogueIdentity: String?,
    val error: String?,
) {
    fun toModel() = TorrentJob(
        id, infoHash, name, uri, saveDir, resumePath,
        TorrentState.valueOf(state), totalBytes, downloadedBytes,
        downloadRate, uploadRate, peers, ignoredFiles, catalogueIdentity, error,
    )

    companion object {
        fun from(job: TorrentJob) = TorrentJobEntity(
            id = job.id,
            infoHash = job.infoHash,
            name = job.name,
            uri = job.uri,
            saveDir = job.saveDir,
            resumePath = job.resumePath,
            state = job.state.name,
            totalBytes = job.totalBytes,
            downloadedBytes = job.downloadedBytes,
            downloadRate = job.downloadRate,
            uploadRate = job.uploadRate,
            peers = job.peers,
            ignoredFiles = job.ignoredFiles,
            catalogueIdentity = job.catalogueIdentity,
            error = job.error,
        )
    }
}

@Dao
interface TorrentDao {
    @Upsert
    suspend fun upsert(entity: TorrentJobEntity): Long

    @Query("SELECT * FROM torrent_job WHERE id = :id")
    suspend fun get(id: Long): TorrentJobEntity?

    @Query("SELECT * FROM torrent_job WHERE infoHash = :infoHash")
    suspend fun forHash(infoHash: String): List<TorrentJobEntity>

    @Query(
        """
        SELECT * FROM torrent_job WHERE infoHash = :infoHash
        ORDER BY CASE state
            WHEN 'DOWNLOADING' THEN 0
            WHEN 'QUEUED' THEN 1
            WHEN 'PAUSED' THEN 2
            WHEN 'COMPLETED' THEN 3
            WHEN 'FAILED' THEN 4
            ELSE 5
        END, id DESC
        LIMIT 1
        """,
    )
    suspend fun byHash(infoHash: String): TorrentJobEntity?

    @Query("DELETE FROM torrent_job WHERE infoHash = :infoHash AND id != :keepId AND state IN ('CANCELLED','FAILED')")
    suspend fun deleteStale(infoHash: String, keepId: Long)

    @Query("SELECT * FROM torrent_job ORDER BY id ASC")
    suspend fun all(): List<TorrentJobEntity>

    @Query("SELECT * FROM torrent_job WHERE state IN ('QUEUED','DOWNLOADING','PAUSED') ORDER BY id ASC")
    suspend fun active(): List<TorrentJobEntity>

    @Query("DELETE FROM torrent_job WHERE id = :id")
    suspend fun delete(id: Long)
}

@Database(entities = [TorrentJobEntity::class], version = 1, exportSchema = false)
abstract class TorrentDatabase : RoomDatabase() {
    abstract fun torrentDao(): TorrentDao
}
