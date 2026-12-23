package com.example.sync

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.model.CraigslistConfig
import com.example.model.CraigslistGig

data class FreshGigAlert(
    val gig: CraigslistGig,
    val category: String
)

object CraigslistNotificationHelper {
    const val CHANNEL_ID = "fresh_craigslist_channel"
    const val GROUP_KEY_FRESH = "com.example.FRESH_CRAIGSLIST_GROUP"
    private const val SUMMARY_NOTIFICATION_ID = 9001
    private const val MAX_INDIVIDUAL_NOTIFICATIONS = 3

    const val ACTION_OPEN_CRAIGSLIST_GIG = "com.example.ACTION_OPEN_CRAIGSLIST_GIG"
    const val EXTRA_GIG_ID = "extra_open_gig_id"
    const val EXTRA_GIG_TITLE = "extra_open_gig_title"
    const val EXTRA_GIG_LINK = "extra_open_gig_link"
    const val EXTRA_GIG_DESCRIPTION = "extra_open_gig_description"
    const val EXTRA_GIG_DATE = "extra_open_gig_date"
    const val EXTRA_GIG_CITY = "extra_open_gig_city"
    const val EXTRA_GIG_CATEGORY = "extra_open_gig_category"

    fun ensureNotificationChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val name = context.getString(R.string.notification_channel_fresh_name)
            val descriptionText = context.getString(R.string.notification_channel_fresh_description)
            val channel = NotificationChannel(
                CHANNEL_ID,
                name,
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = descriptionText
            }
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(channel)
        }
    }

    fun hasNotificationPermission(context: Context): Boolean {
        val granted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        return granted && NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    fun postFreshGigNotifications(context: Context, freshAlerts: List<FreshGigAlert>) {
        if (freshAlerts.isEmpty()) return
        ensureNotificationChannel(context)
        if (!hasNotificationPermission(context)) return

        val notificationManager = NotificationManagerCompat.from(context)
        val individualAlerts = freshAlerts.take(MAX_INDIVIDUAL_NOTIFICATIONS)

        individualAlerts.forEachIndexed { index, alert ->
            val gig = alert.gig
            val sectionLabel = CraigslistConfig.getSectionLabel(alert.category)
            val cityName = CraigslistConfig.getCityDisplayName(gig.city)
            val contentTitle = context.getString(
                R.string.notification_new_listing_title,
                sectionLabel,
                cityName
            )
            val openAppIntent = buildOpenGigIntent(context, alert)
            val requestCode = gig.id.hashCode() and 0x7FFFFFFF
            val openAppPendingIntent = PendingIntent.getActivity(
                context,
                requestCode,
                openAppIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val builder = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification_craigslist)
                .setContentTitle(contentTitle)
                .setContentText(gig.displayTitle)
                .setStyle(NotificationCompat.BigTextStyle().bigText(gig.displayTitle))
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setAutoCancel(true)
                .setGroup(GROUP_KEY_FRESH)
                .setContentIntent(openAppPendingIntent)

            // Add direct browser action when URL is safe http/https
            if (isSafeHttpUrl(gig.link)) {
                val browserIntent = Intent(Intent.ACTION_VIEW, Uri.parse(gig.link)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                val browserPendingIntent = PendingIntent.getActivity(
                    context,
                    (requestCode + 17 + index) and 0x7FFFFFFF,
                    browserIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                builder.addAction(
                    R.drawable.ic_notification_craigslist,
                    context.getString(R.string.notification_action_open_browser),
                    browserPendingIntent
                )
            }

            try {
                notificationManager.notify(requestCode, builder.build())
            } catch (_: SecurityException) {
                // Permission may have been revoked right before notify
            }
        }

        if (freshAlerts.size > 1) {
            val inboxStyle = NotificationCompat.InboxStyle()
            freshAlerts.take(5).forEach { alert ->
                val sectionLabel = CraigslistConfig.getSectionLabel(alert.category)
                inboxStyle.addLine("$sectionLabel: ${alert.gig.displayTitle}")
            }
            val remaining = freshAlerts.size - 5
            if (remaining > 0) {
                inboxStyle.setSummaryText(
                    context.getString(R.string.notification_summary_more, remaining)
                )
            }

            val summaryIntent = buildOpenGigIntent(context, freshAlerts.first())
            val summaryPendingIntent = PendingIntent.getActivity(
                context,
                SUMMARY_NOTIFICATION_ID,
                summaryIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val summaryNotification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification_craigslist)
                .setContentTitle(
                    context.getString(R.string.notification_summary_title, freshAlerts.size)
                )
                .setContentText(freshAlerts.first().gig.displayTitle)
                .setStyle(inboxStyle)
                .setGroup(GROUP_KEY_FRESH)
                .setGroupSummary(true)
                .setAutoCancel(true)
                .setContentIntent(summaryPendingIntent)
                .build()

            try {
                notificationManager.notify(SUMMARY_NOTIFICATION_ID, summaryNotification)
            } catch (_: SecurityException) {
                // Permission may have been revoked right before notify
            }
        }
    }

    fun buildOpenGigIntent(context: Context, alert: FreshGigAlert): Intent {
        return Intent(context, MainActivity::class.java).apply {
            action = ACTION_OPEN_CRAIGSLIST_GIG
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_GIG_ID, alert.gig.id)
            putExtra(EXTRA_GIG_TITLE, alert.gig.title)
            putExtra(EXTRA_GIG_LINK, alert.gig.link)
            putExtra(EXTRA_GIG_DESCRIPTION, alert.gig.description)
            putExtra(EXTRA_GIG_DATE, alert.gig.date)
            putExtra(EXTRA_GIG_CITY, alert.gig.city)
            putExtra(EXTRA_GIG_CATEGORY, alert.category)
        }
    }

    fun extractGigAlertFromIntent(intent: Intent?): FreshGigAlert? {
        if (intent == null) return null
        if (intent.action != ACTION_OPEN_CRAIGSLIST_GIG) return null
        val id = intent.getStringExtra(EXTRA_GIG_ID) ?: return null
        val title = intent.getStringExtra(EXTRA_GIG_TITLE) ?: return null
        val link = intent.getStringExtra(EXTRA_GIG_LINK) ?: return null
        val description = intent.getStringExtra(EXTRA_GIG_DESCRIPTION) ?: ""
        val date = intent.getStringExtra(EXTRA_GIG_DATE) ?: ""
        val city = intent.getStringExtra(EXTRA_GIG_CITY) ?: ""
        val category = intent.getStringExtra(EXTRA_GIG_CATEGORY) ?: CraigslistConfig.sections.first().code
        return FreshGigAlert(
            gig = CraigslistGig(
                id = id,
                title = title,
                link = link,
                description = description,
                date = date,
                city = city
            ),
            category = category
        )
    }

    private fun isSafeHttpUrl(url: String): Boolean {
        val lower = url.trim().lowercase()
        return lower.startsWith("https://") || lower.startsWith("http://")
    }
}
