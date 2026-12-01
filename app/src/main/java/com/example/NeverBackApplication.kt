package com.example

import android.app.Application
import androidx.work.Configuration
import com.example.data.local.NeverBackDatabase
import com.example.data.local.PreferencesManager
import com.example.data.repository.NeverBackRepository
import com.example.system.NotificationHelper
import com.example.system.ProtectionScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class NeverBackApplication : Application(), Configuration.Provider {
    val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setMinimumLoggingLevel(android.util.Log.INFO)
            .build()

    val database: NeverBackDatabase by lazy {
        NeverBackDatabase.build(this)
    }

    val preferencesManager: PreferencesManager by lazy {
        PreferencesManager(this)
    }

    val repository: NeverBackRepository by lazy {
        NeverBackRepository(database, preferencesManager)
    }

    override fun onCreate() {
        super.onCreate()
        NotificationHelper.ensureChannels(this)
        applicationScope.launch {
            NeverBackDatabase.seedDefaults(database)
            ProtectionScheduler.syncAllSchedules(this@NeverBackApplication)
        }
    }
}
