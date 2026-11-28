package app.gamenative.library

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Upsert
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "library_game")
data class LibraryGameEntity(
    @PrimaryKey val id: String,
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

@Dao
interface LibraryDao {
    @Upsert
    suspend fun upsert(entity: LibraryGameEntity)

    @Query("SELECT * FROM library_game WHERE id = :id")
    suspend fun get(id: String): LibraryGameEntity?

    @Query("SELECT * FROM library_game ORDER BY favorite DESC, title COLLATE NOCASE ASC")
    fun observe(): Flow<List<LibraryGameEntity>>

    @Query("SELECT * FROM library_game")
    suspend fun all(): List<LibraryGameEntity>

    @Query("DELETE FROM library_game WHERE id = :id")
    suspend fun delete(id: String)
}

@Database(entities = [LibraryGameEntity::class], version = 2, exportSchema = false)
abstract class LibraryDatabase : RoomDatabase() {
    abstract fun libraryDao(): LibraryDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE library_game ADD COLUMN runtimeProfile TEXT NOT NULL DEFAULT ''")
            }
        }
    }
}
