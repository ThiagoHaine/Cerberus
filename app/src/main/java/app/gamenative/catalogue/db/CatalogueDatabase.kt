package app.gamenative.catalogue.db

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [CatalogueGameEntity::class],
    version = 2,
    exportSchema = false,
)
abstract class CatalogueDatabase : RoomDatabase() {
    abstract fun catalogueDao(): CatalogueDao
}
