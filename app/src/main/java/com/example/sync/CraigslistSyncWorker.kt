package com.example.sync

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.data.local.DatabaseProvider
import com.example.model.CraigslistConfig
import com.example.model.CraigslistGig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

class CraigslistSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val prefs = applicationContext.getSharedPreferences(
            CraigslistConfig.PREFS_NAME,
            Context.MODE_PRIVATE
        )
        val isEnabled = prefs.getBoolean(CraigslistConfig.KEY_BACKGROUND_SYNC_ENABLED, true)
        if (!isEnabled) {
            return Result.success()
        }

        val repository = DatabaseProvider.getRepository(applicationContext)
        val ignoreTitleCase = prefs.getBoolean(CraigslistConfig.KEY_IGNORE_CAPITALIZED_TITLES, false)
        val hasSeededBefore = prefs.getBoolean(CraigslistConfig.KEY_HAS_SEEDED_SEEN_GIGS, false)

        val seenIds = repository.getAllSeenIds().toHashSet()
        val isBaselineSeed = !hasSeededBefore && seenIds.isEmpty()

        val freshAlerts = mutableListOf<FreshGigAlert>()
        var totalSuccessfulRequests = 0
        var totalRequests = 0
        val semaphore = Semaphore(CraigslistConfig.MAX_CONCURRENT_REQUESTS)

        try {
            // Process one Craigslist section at a time to keep heap usage bounded
            for (section in CraigslistConfig.sections) {
                val sectionGigs: List<CraigslistGig> = coroutineScope {
                    CraigslistConfig.targetCities.map { city ->
                        async {
                            semaphore.withPermit {
                                totalRequests++
                                try {
                                    val fetched = repository.fetchGigs(
                                        cityPrefix = city,
                                        category = section.code,
                                        postal = CraigslistConfig.getPostalForCity(city),
                                        searchDistance = 1000
                                    )
                                    totalSuccessfulRequests++
                                    fetched
                                } catch (ce: CancellationException) {
                                    throw ce
                                } catch (_: Exception) {
                                    emptyList()
                                }
                            }
                        }
                    }.awaitAll().flatten().distinctBy { it.id }
                }

                if (sectionGigs.isNotEmpty()) {
                    val unseenInSection = sectionGigs.filter { gig -> seenIds.add(gig.id) }
                    if (unseenInSection.isNotEmpty()) {
                        repository.markGigsSeen(unseenInSection, section.code)
                        if (!isBaselineSeed) {
                            val notifiable = if (ignoreTitleCase) {
                                unseenInSection.filterNot {
                                    CraigslistConfig.isTitleCaseExceptConjunctions(it.displayTitle)
                                }
                            } else {
                                unseenInSection
                            }
                            notifiable.forEach { gig ->
                                freshAlerts.add(FreshGigAlert(gig = gig, category = section.code))
                            }
                        }
                    }
                }
            }

            if (totalRequests > 0 && totalSuccessfulRequests == 0) {
                prefs.edit()
                    .putLong(CraigslistConfig.KEY_LAST_SYNC_MILLIS, System.currentTimeMillis())
                    .putString(CraigslistConfig.KEY_LAST_SYNC_STATUS, "Network unavailable, will retry")
                    .apply()
                return Result.retry()
            }

            repository.pruneOldSeenGigs(CraigslistConfig.SEEN_RETENTION_DAYS)

            val now = System.currentTimeMillis()
            val statusMessage = if (isBaselineSeed) {
                "Initial scan complete — tracking ${seenIds.size} listings"
            } else if (freshAlerts.isNotEmpty()) {
                "Found ${freshAlerts.size} fresh listings"
            } else {
                "All caught up — no fresh listings"
            }

            prefs.edit()
                .putBoolean(CraigslistConfig.KEY_HAS_SEEDED_SEEN_GIGS, true)
                .putLong(CraigslistConfig.KEY_LAST_SYNC_MILLIS, now)
                .putInt(CraigslistConfig.KEY_LAST_FRESH_COUNT, freshAlerts.size)
                .putString(CraigslistConfig.KEY_LAST_SYNC_STATUS, statusMessage)
                .apply()

            if (!isBaselineSeed && freshAlerts.isNotEmpty()) {
                CraigslistNotificationHelper.postFreshGigNotifications(
                    context = applicationContext,
                    freshAlerts = freshAlerts
                )
            }

            return Result.success()
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            prefs.edit()
                .putLong(CraigslistConfig.KEY_LAST_SYNC_MILLIS, System.currentTimeMillis())
                .putString(CraigslistConfig.KEY_LAST_SYNC_STATUS, "Check failed: ${e.localizedMessage ?: "unknown error"}")
                .apply()
            return Result.retry()
        }
    }
}
