package app.gamenative.catalogue

import android.content.Context
import androidx.room.Room
import okhttp3.HttpUrl.Companion.toHttpUrl
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import app.gamenative.catalogue.db.CatalogueDatabase
import app.gamenative.catalogue.db.CatalogueGameEntity
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * A busca por nome consulta o storesearch público uma vez e grava só o nome.
 * A ficha completa vem depois, sob demanda. Uma falha não apaga o índice.
 */
class CatalogueRepository internal constructor(
    private val dao: app.gamenative.catalogue.db.CatalogueDao,
    private val client: SteamStoreClient,
    private val clock: () -> Long = System::currentTimeMillis,
    private val pageSize: Int = 20,
) {
    @Volatile private var mostPlayedRanks: List<Int> = emptyList()
    @Volatile private var mostPlayedFetchedAt: Long = 0L

    fun observe(appId: Int): Flow<CatalogueGame?> = dao.observe(appId).map { it?.toModel() }

    /** Ficha já gravada, sem rede. */
    suspend fun peek(appId: Int): CatalogueGame? = dao.get(appId)?.toModel()

    /**
     * Lê um documento público da Steam pelo mesmo cliente da ficha.
     * Só loja e API públicas; o intervalo mínimo entre chamadas permanece.
     */
    internal suspend fun fetchStoreDocument(url: String): String {
        val host = url.toHttpUrl().host
        if (host != "store.steampowered.com" && host != "api.steampowered.com") {
            throw CatalogueException.Http(400)
        }
        return client.fetch(url)
    }

    suspend fun details(appId: Int): CatalogueGame {
        val cached = dao.get(appId)?.toModel()
        val language = SteamLanguages.code()
        if (cached != null && cached.detailsFetched && cached.sourceUrl.contains("l=$language")) return cached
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
        val language = SteamLanguages.code()
        var parsed = SteamAppDetailsParser.parse(appId, body, clock(), client.sourceUrl(appId, language))
        if (language != "english" && parsed.shortDescription.isBlank() && parsed.description.isBlank()) {
            val english = try {
                client.fetchAppDetails(appId, "english")
            } catch (_: Exception) {
                null
            }
            if (english != null) {
                parsed = SteamAppDetailsParser.parse(appId, english, clock(), client.sourceUrl(appId, "english"))
            }
        }
        val game = parsed.copy(detailsFetched = true)
        dao.upsert(CatalogueGameEntity.from(game))
        return game
    }

    /**
     * A non-empty query asks the public store search for this page (`start` equals the cursor).
     * Each hit is stored locally. The next cursor exists when the source returned a full page.
     * A network or parse failure leaves the previous index and returns the local page instead.
     * storesearch and appdetails do not use an API key. The on-device cache is for this user's
     * own lookups. See https://steamcommunity.com/dev/apiterms
     */
    suspend fun search(query: String, cursor: String? = null): CataloguePage {
        val offset = cursor?.toIntOrNull()?.coerceAtLeast(0) ?: 0
        val trimmed = query.trim()
        val folded = CatalogueText.fold(trimmed)
        if (trimmed.isNotEmpty()) {
            try {
                val body = client.fetchStoreSearch(trimmed, offset)
                val parsed = SteamStoreSearchParser.parse(body, clock(), client.searchUrl(trimmed, offset))
                parsed.games.forEach { indexHit(it) }
                val next = if (parsed.rawCount >= pageSize) (offset + parsed.rawCount).toString() else null
                return CataloguePage(parsed.games, next)
            } catch (_: Exception) {
                // The local index stays. The page below is whatever was already stored.
            }
        }
        val rows = dao.search(folded, pageSize, offset)
            .map { it.toModel() }
            .filter { CatalogueProducts.acceptsTitle(it.name) }
        val next = if (rows.size == pageSize) (offset + pageSize).toString() else null
        return CataloguePage(rows, next)
    }

    /**
     * Empty Explore listing: public most-played chart, names/assets resolved in bulk via GetItems.
     * Ranks stay in memory for [MOST_PLAYED_TTL_MS]. Chart endpoints do not use an API key.
     */
    suspend fun mostPlayed(cursor: String? = null): CataloguePage {
        val offset = cursor?.toIntOrNull()?.coerceAtLeast(0) ?: 0
        val ranks = loadMostPlayedRanks()
        if (ranks.isEmpty()) return CataloguePage(emptyList(), null)
        val slice = ranks.drop(offset).take(pageSize)
        val games = resolveChartGames(slice)
        val next = if (offset + slice.size < ranks.size) (offset + slice.size).toString() else null
        return CataloguePage(games, next)
    }

    private suspend fun loadMostPlayedRanks(): List<Int> {
        val now = clock()
        val cached = mostPlayedRanks
        if (cached.isNotEmpty() && now - mostPlayedFetchedAt in 0..MOST_PLAYED_TTL_MS) return cached
        return try {
            val body = client.fetchMostPlayed()
            SteamChartsParser.parseMostPlayed(body).also { ranks ->
                mostPlayedRanks = ranks
                mostPlayedFetchedAt = now
            }
        } catch (_: Exception) {
            cached
        }
    }

    private suspend fun resolveChartGames(appIds: List<Int>): List<CatalogueGame> {
        if (appIds.isEmpty()) return emptyList()
        val cached = appIds.mapNotNull { id -> dao.get(id)?.toModel()?.takeIf { it.name.isNotBlank() } }
            .associateBy { it.appId }
        val missing = appIds.filter { it !in cached }
        val fetched = if (missing.isEmpty()) {
            emptyMap()
        } else {
            try {
                val language = SteamLanguages.code()
                val body = client.fetchStoreItems(missing, language)
                SteamChartsParser.parseStoreItems(body, clock(), client.storeItemsUrl(missing, language))
                    .onEach { indexHit(it) }
                    .associateBy { it.appId }
            } catch (_: Exception) {
                emptyMap()
            }
        }
        return appIds.mapNotNull { id ->
            (fetched[id] ?: cached[id])?.takeIf { CatalogueProducts.acceptsTitle(it.name) }
        }
    }

    private suspend fun indexHit(hit: CatalogueGame) {
        val existing = dao.get(hit.appId)
        if (existing?.detailsFetched == true) {
            dao.updateName(hit.appId, hit.name, hit.searchName)
        } else {
            dao.upsert(CatalogueGameEntity.from(hit))
        }
    }

    companion object {
        private const val MOST_PLAYED_TTL_MS = 60L * 60L * 1000L

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE catalogue_game ADD COLUMN detailsFetched INTEGER NOT NULL DEFAULT 0")
                db.execSQL("UPDATE catalogue_game SET detailsFetched = 1 WHERE sourceUrl LIKE '%appdetails%'")
            }
        }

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
            ).addMigrations(MIGRATION_1_2).build()
            return CatalogueRepository(database.catalogueDao(), client, clock)
        }
    }
}
