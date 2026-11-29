package app.gamenative.download

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request

fun interface AppInfoSource {
    suspend fun info(appId: Long): SteamAppInfo?
}

interface SteamAppInfoCache {
    suspend fun get(appId: Long): SteamAppInfo?
    suspend fun put(info: SteamAppInfo, fetchedAt: Long, sourceUrl: String)
}

/**
 * Consulta `https://api.steamcmd.net/v1/info/{appId}` sem conta e sem chave.
 * O resultado fica no SQLite. Se a rede falhar, a instalação segue com o cache
 * ou sem metadados. Outro provedor pode substituir [AppInfoSource].
 */
class SteamAppInfoProvider(
    private val cache: SteamAppInfoCache,
    private val fetch: suspend (Long) -> String = ::fetchDocument,
    private val clock: () -> Long = System::currentTimeMillis,
    private val sleep: suspend (Long) -> Unit = { delay(it) },
) : AppInfoSource {
    override suspend fun info(appId: Long): SteamAppInfo? {
        var last: SteamAppInfo? = cache.get(appId)
        repeat(ATTEMPTS) { attempt ->
            try {
                val body = fetch(appId)
                val parsed = SteamAppInfoParser.parse(body, appId) ?: return last
                cache.put(parsed, clock(), sourceUrl(appId))
                return parsed
            } catch (_: Exception) {
                if (attempt < ATTEMPTS - 1) sleep(200L shl attempt)
            }
        }
        return last
    }

    companion object {
        const val ATTEMPTS = 3
        private val json = Json { ignoreUnknownKeys = true }
        private val launches = ListSerializer(SteamLaunchConfig.serializer())

        fun sourceUrl(appId: Long) = "https://api.steamcmd.net/v1/info/$appId"

        suspend fun fetchDocument(appId: Long): String = withContext(Dispatchers.IO) {
            val request = Request.Builder()
                .url(sourceUrl(appId))
                .header("Accept", "application/json")
                .header("User-Agent", "Cerberus/0.1.0")
                .build()
            http().newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                response.body?.string().orEmpty()
            }
        }

        private fun http() = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .callTimeout(20, TimeUnit.SECONDS)
            .build()

        @Volatile private var instance: SteamAppInfoProvider? = null

        fun create(context: Context): SteamAppInfoProvider {
            instance?.let { return it }
            return synchronized(this) {
                instance ?: SteamAppInfoProvider(RoomSteamAppInfoCache.create(context.applicationContext)).also {
                    instance = it
                }
            }
        }

        internal fun encode(info: SteamAppInfo): String = json.encodeToString(launches, info.launches)

        internal fun decode(appId: Long, name: String?, installDir: String?, payload: String): SteamAppInfo =
            SteamAppInfo(appId, name, installDir, json.decodeFromString(launches, payload))
    }
}

@Entity(tableName = "steam_app_info")
data class SteamAppInfoEntity(
    @PrimaryKey val appId: Long,
    val name: String?,
    val installDir: String?,
    val launchesJson: String,
    val fetchedAt: Long,
    val sourceUrl: String,
)

@Dao
interface SteamAppInfoDao {
    @Query("SELECT * FROM steam_app_info WHERE appId = :appId")
    suspend fun get(appId: Long): SteamAppInfoEntity?

    @Upsert
    suspend fun upsert(entity: SteamAppInfoEntity)
}

@Database(entities = [SteamAppInfoEntity::class], version = 1, exportSchema = false)
abstract class SteamAppInfoDatabase : RoomDatabase() {
    abstract fun dao(): SteamAppInfoDao
}

class RoomSteamAppInfoCache(private val dao: SteamAppInfoDao) : SteamAppInfoCache {
    override suspend fun get(appId: Long): SteamAppInfo? {
        val row = dao.get(appId) ?: return null
        return SteamAppInfoProvider.decode(row.appId, row.name, row.installDir, row.launchesJson)
    }

    override suspend fun put(info: SteamAppInfo, fetchedAt: Long, sourceUrl: String) {
        dao.upsert(
            SteamAppInfoEntity(
                appId = info.appId,
                name = info.name,
                installDir = info.installDir,
                launchesJson = SteamAppInfoProvider.encode(info),
                fetchedAt = fetchedAt,
                sourceUrl = sourceUrl,
            ),
        )
    }

    companion object {
        fun create(context: Context): RoomSteamAppInfoCache {
            val database = Room.databaseBuilder(context, SteamAppInfoDatabase::class.java, "cerberus-appinfo.db").build()
            return RoomSteamAppInfoCache(database.dao())
        }
    }
}
