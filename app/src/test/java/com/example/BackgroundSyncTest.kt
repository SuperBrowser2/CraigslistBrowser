package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.GigDatabase
import com.example.data.local.SeenGig
import com.example.model.CraigslistConfig
import com.example.model.CraigslistGig
import com.example.sync.CraigslistNotificationHelper
import com.example.sync.FreshGigAlert
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BackgroundSyncTest {

    @Test
    fun configHasAllSectionsCitiesAnd33MinuteInterval() {
        assertEquals(33L, CraigslistConfig.SYNC_INTERVAL_MINUTES)
        assertEquals(listOf("sof", "web", "cpg"), CraigslistConfig.sections.map { it.code })
        assertEquals(40, CraigslistConfig.targetCities.size)
        assertEquals("San Francisco Bay Area", CraigslistConfig.getCityDisplayName("sfbay"))
        assertEquals("Web Design", CraigslistConfig.getSectionLabel("web"))
    }

    @Test
    fun notificationIntentRoundTripsExactCraigslistGig() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val alert = FreshGigAlert(
            gig = CraigslistGig(
                id = "7771234567",
                title = "Build responsive landing page",
                link = "https://sfbay.craigslist.org/sfc/web/d/landing-page/7771234567.html",
                description = "Need a quick landing page.",
                date = "2026-12-22T12:00:00-08:00",
                city = "sfbay"
            ),
            category = "web"
        )

        val intent = CraigslistNotificationHelper.buildOpenGigIntent(context, alert)
        val extracted = CraigslistNotificationHelper.extractGigAlertFromIntent(intent)

        assertNotNull(extracted)
        assertEquals("7771234567", extracted?.gig?.id)
        assertEquals("Build responsive landing page", extracted?.gig?.title)
        assertEquals(alert.gig.link, extracted?.gig?.link)
        assertEquals("sfbay", extracted?.gig?.city)
        assertEquals("web", extracted?.category)

        intent.action = null
        assertNull(CraigslistNotificationHelper.extractGigAlertFromIntent(intent))
    }

    @Test
    fun seenGigDaoRemembersDuplicatesAndPrunesOldEntries() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, GigDatabase::class.java)
            .allowMainThreadQueries()
            .build()

        try {
            val dao = db.seenGigDao()
            val now = 1_000_000_000L
            val oldTime = now - (31L * 24L * 60L * 60L * 1000L)

            dao.insertAll(
                listOf(
                    SeenGig(id = "old-1", category = "sof", city = "sfbay", title = "Old gig", link = "https://example.com/1", seenAt = oldTime),
                    SeenGig(id = "new-1", category = "web", city = "newyork", title = "New gig", link = "https://example.com/2", seenAt = now),
                    SeenGig(id = "new-1", category = "web", city = "newyork", title = "Duplicate gig", link = "https://example.com/2", seenAt = now + 5000L)
                )
            )

            assertEquals(2, dao.getSeenCount())
            val ids = dao.getAllSeenIds()
            assertTrue(ids.contains("old-1"))
            assertTrue(ids.contains("new-1"))

            dao.pruneOlderThan(now - (30L * 24L * 60L * 60L * 1000L))
            assertEquals(listOf("new-1"), dao.getAllSeenIds())
        } finally {
            db.close()
        }
    }
}
