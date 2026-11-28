package app.gamenative.db

import androidx.room.Database
import androidx.room.RoomDatabase
import app.gamenative.data.LibraryPlayHistory
import app.gamenative.db.dao.LibraryPlayHistoryDao

const val DATABASE_NAME = "pluvia.db"

/**
 * Store catalogues (Steam, Epic, GOG, Amazon, EA, Ubisoft, Nexus) are not opened.
 * Containers live on disk. This database only keeps local play history.
 */
@Database(
    entities = [
        LibraryPlayHistory::class,
    ],
    version = 32,
    exportSchema = false,
)
abstract class PluviaDatabase : RoomDatabase() {
    abstract fun libraryPlayHistoryDao(): LibraryPlayHistoryDao
}
