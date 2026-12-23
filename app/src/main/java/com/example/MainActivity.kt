package com.example

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.example.data.local.DatabaseProvider
import com.example.data.repository.GigRepository
import com.example.model.CraigslistConfig
import com.example.sync.CraigslistNotificationHelper
import com.example.sync.CraigslistSyncScheduler
import com.example.ui.screens.MainScreen
import com.example.ui.viewmodel.GigViewModel

class MainActivity : ComponentActivity() {
    private lateinit var repository: GigRepository
    private lateinit var viewModel: GigViewModel

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val sharedPrefs = getSharedPreferences(CraigslistConfig.PREFS_NAME, Context.MODE_PRIVATE)
        repository = DatabaseProvider.getRepository(applicationContext)

        viewModel = ViewModelProvider(this, object : ViewModelProvider.Factory {
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                if (modelClass.isAssignableFrom(GigViewModel::class.java)) {
                    @Suppress("UNCHECKED_CAST")
                    return GigViewModel(repository, sharedPrefs) as T
                }
                throw IllegalArgumentException("Unknown ViewModel class")
            }
        })[GigViewModel::class.java]

        // Setup notification channel and schedule the 33-minute background check
        CraigslistNotificationHelper.ensureNotificationChannel(applicationContext)
        if (sharedPrefs.getBoolean(CraigslistConfig.KEY_BACKGROUND_SYNC_ENABLED, true)) {
            CraigslistSyncScheduler.schedulePeriodicSync(applicationContext)
        }

        handleNotificationIntent(intent)

        enableEdgeToEdge()
        setContent {
            MainScreen(viewModel = viewModel)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleNotificationIntent(intent)
    }

    private fun handleNotificationIntent(intent: Intent?) {
        val alert = CraigslistNotificationHelper.extractGigAlertFromIntent(intent) ?: return
        viewModel.onNotificationGigClicked(alert)
        // Clear action so configuration changes don't re-trigger navigation
        intent?.action = null
    }
}
