package app.gamenative.catalogue.db

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface CatalogueDao {
    @Query("SELECT * FROM catalogue_game WHERE appId = :appId")
    suspend fun get(appId: Int): CatalogueGameEntity?

    @Query("SELECT * FROM catalogue_game WHERE appId = :appId")
    fun observe(appId: Int): Flow<CatalogueGameEntity?>

    @Upsert
    suspend fun upsert(entity: CatalogueGameEntity)

    @Query("UPDATE catalogue_game SET name = :name, searchName = :searchName WHERE appId = :appId")
    suspend fun updateName(appId: Int, name: String, searchName: String)

    @Query("SELECT COUNT(*) FROM catalogue_game")
    suspend fun count(): Int

    @Query(
        """
        SELECT * FROM catalogue_game
        WHERE (:query = '' OR searchName LIKE '%' || :query || '%' OR CAST(appId AS TEXT) LIKE '%' || :query || '%')
        ORDER BY fetchedAt DESC, name COLLATE NOCASE ASC
        LIMIT :limit OFFSET :offset
        """,
    )
    suspend fun search(query: String, limit: Int, offset: Int): List<CatalogueGameEntity>
}
