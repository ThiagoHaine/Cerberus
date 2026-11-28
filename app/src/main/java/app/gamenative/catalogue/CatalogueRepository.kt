package app.gamenative.catalogue

import android.content.Context
import androidx.room.Room
import app.gamenative.catalogue.db.CatalogueDatabase
import app.gamenative.catalogue.db.CatalogueGameEntity
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Cache local das fichas públicas. A busca não chama a rede.
 * Uma falha de rede ou de parsing não apaga linhas já gravadas.
 */
class CatalogueRepository internal constructor(
    private val dao: app.gamenative.catalogue.db.CatalogueDao,
    private val client: SteamStoreClient,
    private val clock: () -> Long = System::currentTimeMillis,
    private val pageSize: Int = 20,
) {
    fun observe(appId: Int): Flow<CatalogueGame?> = dao.observe(appId).map { it?.toModel() }

    suspend fun details(appId: Int): CatalogueGame {
        dao.get(appId)?.let { return it.toModel() }
        return refresh(appId)
    }

    suspend fun refresh(appId: Int): CatalogueGame {
        val body = try {
            client.fetchAppDetails(appId)
        } catch (io: IOException) {
            dao.get(appId)?.let { return it.toModel() }
            throw CatalogueException.Offline()
        } catch (failure: CatalogueException) {
            if (failure is CatalogueException.RateLimited || failure is CatalogueException.Http) {
                dao.get(appId)?.let { return it.toModel() }
            }
            throw failure
        }
        val game = SteamAppDetailsParser.parse(appId, body, clock(), client.sourceUrl(appId))
        dao.upsert(CatalogueGameEntity.from(game))
        return game
    }

    suspend fun search(query: String, cursor: String? = null): CataloguePage {
        val offset = cursor?.toIntOrNull()?.coerceAtLeast(0) ?: 0
        val folded = CatalogueText.fold(query.trim())
        val rows = dao.search(folded, pageSize, offset)
        val next = if (rows.size == pageSize) (offset + pageSize).toString() else null
        return CataloguePage(rows.map { it.toModel() }, next)
    }

    companion object {
        @Volatile private var instance: CatalogueRepository? = null

        fun get(context: Context): CatalogueRepository {
            instance?.let { return it }
            return synchronized(this) {
                instance ?: create(context.applicationContext).also { instance = it }
            }
        }

        internal fun create(
            context: Context,
            client: SteamStoreClient = SteamStoreClient(),
            clock: () -> Long = System::currentTimeMillis,
        ): CatalogueRepository {
            val database = Room.databaseBuilder(
                context,
                CatalogueDatabase::class.java,
                "cerberus-catalogue.db",
            ).build()
            return CatalogueRepository(database.catalogueDao(), client, clock)
        }
    }
}
