package app.gamenative.explore

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert

@Entity(tableName = "explore_blob")
data class ExploreBlobEntity(
    @PrimaryKey val key: String,
    val body: String,
    val fetchedAt: Long,
)

@Dao
interface ExploreCacheDao {
    @Query("SELECT * FROM explore_blob WHERE key = :key")
    suspend fun get(key: String): ExploreBlobEntity?

    @Upsert
    suspend fun upsert(entity: ExploreBlobEntity)

    @Query("DELETE FROM explore_blob WHERE key = :key")
    suspend fun delete(key: String)
}

@Database(entities = [ExploreBlobEntity::class], version = 1, exportSchema = false)
abstract class ExploreCacheDatabase : RoomDatabase() {
    abstract fun dao(): ExploreCacheDao
}

class ExploreCacheRepository internal constructor(
    private val dao: ExploreCacheDao,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    suspend fun read(key: String, ttlMs: Long): String? {
        val row = dao.get(key) ?: return null
        if (clock() - row.fetchedAt !in 0..ttlMs) return null
        return row.body
    }

    /** Lê o último corpo mesmo vencido, para a tela abrir sem rede. */
    suspend fun readStale(key: String): String? = dao.get(key)?.body

    suspend fun write(key: String, body: String) {
        dao.upsert(ExploreBlobEntity(key, body, clock()))
    }

    suspend fun delete(key: String) {
        dao.delete(key)
    }

    companion object {
        @Volatile private var instance: ExploreCacheRepository? = null

        fun get(context: Context): ExploreCacheRepository {
            instance?.let { return it }
            return synchronized(this) {
                instance ?: ExploreCacheRepository(
                    Room.databaseBuilder(context.applicationContext, ExploreCacheDatabase::class.java, "cerberus-explore.db")
                        .build()
                        .dao(),
                ).also { instance = it }
            }
        }
    }
}
