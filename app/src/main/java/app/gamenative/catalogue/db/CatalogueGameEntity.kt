package app.gamenative.catalogue.db

import androidx.room.Entity
import androidx.room.PrimaryKey
import app.gamenative.catalogue.CatalogueGame
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

@Entity(tableName = "catalogue_game")
data class CatalogueGameEntity(
    @PrimaryKey val appId: Int,
    val name: String,
    val searchName: String,
    val shortDescription: String,
    val description: String,
    val headerUrl: String?,
    val capsuleUrl: String?,
    val backgroundUrl: String?,
    val genresJson: String,
    val screenshotsJson: String,
    val trailersJson: String,
    val requirements: String,
    val sourceUrl: String,
    val fetchedAt: Long,
    val detailsFetched: Boolean,
) {
    fun toModel(): CatalogueGame = CatalogueGame(
        appId = appId,
        name = name,
        searchName = searchName,
        shortDescription = shortDescription,
        description = description,
        headerUrl = headerUrl,
        capsuleUrl = capsuleUrl,
        backgroundUrl = backgroundUrl,
        genres = json.decodeFromString(listSerializer, genresJson),
        screenshots = json.decodeFromString(listSerializer, screenshotsJson),
        trailers = json.decodeFromString(listSerializer, trailersJson),
        requirements = requirements,
        sourceUrl = sourceUrl,
        fetchedAt = fetchedAt,
        detailsFetched = detailsFetched,
    )

    companion object {
        private val json = Json { ignoreUnknownKeys = true }
        private val listSerializer = ListSerializer(String.serializer())

        fun from(game: CatalogueGame): CatalogueGameEntity = CatalogueGameEntity(
            appId = game.appId,
            name = game.name,
            searchName = game.searchName,
            shortDescription = game.shortDescription,
            description = game.description,
            headerUrl = game.headerUrl,
            capsuleUrl = game.capsuleUrl,
            backgroundUrl = game.backgroundUrl,
            genresJson = json.encodeToString(listSerializer, game.genres),
            screenshotsJson = json.encodeToString(listSerializer, game.screenshots),
            trailersJson = json.encodeToString(listSerializer, game.trailers),
            requirements = game.requirements,
            sourceUrl = game.sourceUrl,
            fetchedAt = game.fetchedAt,
            detailsFetched = game.detailsFetched,
        )
    }
}
