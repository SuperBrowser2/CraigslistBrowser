package com.example.data.local

import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.model.CraigslistGig
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "bookmarked_gigs")
data class BookmarkedGig(
    @PrimaryKey val id: String,
    val title: String,
    val link: String,
    val description: String,
    val date: String,
    val city: String,
    val timestamp: Long = System.currentTimeMillis()
)

// Extension methods for easy database conversions
fun BookmarkedGig.toGig(): CraigslistGig = CraigslistGig(
    id = id,
    title = title,
    link = link,
    description = description,
    date = date,
    city = city
)

fun CraigslistGig.toBookmark(): BookmarkedGig = BookmarkedGig(
    id = id,
    title = title,
    link = link,
    description = description,
    date = date,
    city = city
)

@Dao
interface BookmarkDao {
    @Query("SELECT * FROM bookmarked_gigs ORDER BY timestamp DESC")
    fun getAllBookmarks(): Flow<List<BookmarkedGig>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBookmark(gig: BookmarkedGig)

    @Query("DELETE FROM bookmarked_gigs WHERE id = :id")
    suspend fun deleteBookmarkById(id: String)

    @Query("SELECT EXISTS(SELECT 1 FROM bookmarked_gigs WHERE id = :id)")
    fun observeIsBookmarked(id: String): Flow<Boolean>

    @Query("SELECT EXISTS(SELECT 1 FROM bookmarked_gigs WHERE id = :id)")
    suspend fun isBookmarkedSync(id: String): Boolean
}

@Entity(tableName = "seen_gigs")
data class SeenGig(
    @PrimaryKey val id: String,
    val category: String,
    val city: String,
    val title: String,
    val link: String,
    val seenAt: Long = System.currentTimeMillis()
)

@Dao
interface SeenGigDao {
    @Query("SELECT id FROM seen_gigs")
    suspend fun getAllSeenIds(): List<String>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(gigs: List<SeenGig>)

    @Query("SELECT COUNT(*) FROM seen_gigs")
    suspend fun getSeenCount(): Int

    @Query("SELECT COUNT(*) FROM seen_gigs")
    fun observeSeenCount(): Flow<Int>

    @Query("DELETE FROM seen_gigs WHERE seenAt < :cutoffMillis")
    suspend fun pruneOlderThan(cutoffMillis: Long)
}

@Database(entities = [BookmarkedGig::class, SeenGig::class], version = 2, exportSchema = false)
abstract class GigDatabase : RoomDatabase() {
    abstract fun bookmarkDao(): BookmarkDao
    abstract fun seenGigDao(): SeenGigDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `seen_gigs` (
                        `id` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `city` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `link` TEXT NOT NULL,
                        `seenAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
            }
        }
    }
}
