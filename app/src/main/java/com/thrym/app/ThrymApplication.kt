package com.thrym.app

import com.thrym.app.data.catalog.BuiltInCatalogMaintenance
import com.thrym.app.data.reminder.TrainingReminderNotifier
import com.thrym.app.di.appModule
import com.thrym.app.domain.util.AppLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.koin.android.ext.android.get
import org.koin.android.ext.koin.androidContext
import org.koin.android.ext.koin.androidLogger
import org.koin.core.context.startKoin

class ThrymApplication : android.app.Application() {
    /** Work that belongs to the process, not to a screen. */
    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        startKoin {
            androidLogger()
            androidContext(this@ThrymApplication)
            modules(appModule)
        }

        TrainingReminderNotifier.ensureChannel(this)
        upgradeBuiltInCatalog()
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        // Keeps the channel name in the system settings in the current app language.
        TrainingReminderNotifier.ensureChannel(this)
    }

    /**
     * Adds the built-in exercises of newer catalog versions to an existing database, once per
     * version. Screens that already show exercises update through Room's invalidation.
     */
    private fun upgradeBuiltInCatalog() {
        val maintenance = get<BuiltInCatalogMaintenance>()
        applicationScope.launch {
            runCatching { maintenance.upgradeInstalledCatalog() }
                .onFailure { error -> AppLogger.e(TAG, "Built-in catalog upgrade failed", error) }
        }
    }

    private companion object {
        const val TAG = "ThrymApplication"
    }
}
