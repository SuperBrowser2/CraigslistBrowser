package com.example.data.local

import android.content.Context
import androidx.room.Room
import com.example.data.repository.GigRepository
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

object DatabaseProvider {
    private const val DATABASE_NAME = "craigslist_gigs_database"

    @Volatile
    private var databaseInstance: GigDatabase? = null

    @Volatile
    private var repositoryInstance: GigRepository? = null

    private val sharedHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }

    fun getDatabase(context: Context): GigDatabase {
        return databaseInstance ?: synchronized(this) {
            databaseInstance ?: Room.databaseBuilder(
                context.applicationContext,
                GigDatabase::class.java,
                DATABASE_NAME
            )
                .addMigrations(GigDatabase.MIGRATION_1_2)
                .build()
                .also { databaseInstance = it }
        }
    }

    fun getRepository(context: Context): GigRepository {
        return repositoryInstance ?: synchronized(this) {
            val db = getDatabase(context)
            repositoryInstance ?: GigRepository(
                bookmarkDao = db.bookmarkDao(),
                seenGigDao = db.seenGigDao(),
                httpClient = sharedHttpClient
            ).also { repositoryInstance = it }
        }
    }
}
