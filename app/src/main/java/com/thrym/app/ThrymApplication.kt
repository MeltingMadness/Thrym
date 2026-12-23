package com.thrym.app

import com.thrym.app.crash.CrashReports
import com.thrym.app.data.backup.AutomaticFolderBackup
import com.thrym.app.data.catalog.BuiltInCatalogMaintenance
import com.thrym.app.data.local.DatabaseSafeguard
import com.thrym.app.data.reminder.TrainingReminderNotifier
import com.thrym.app.di.appModule
import com.thrym.app.domain.repository.AppPreferencesRepository
import com.thrym.app.domain.repository.BackupRepository
import com.thrym.app.domain.repository.WorkoutRepository
import com.thrym.app.domain.util.AppLogger
import com.thrym.app.domain.util.BuildInfo
import com.thrym.app.presentation.common.reportEnvironment
import com.thrym.app.presentation.workout.lockscreen.RestTimerLockScreen
import com.thrym.app.presentation.workout.lockscreen.RestTimerNotificationChannels
import com.thrym.shared.backup.SafetyCopyKind
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.koin.android.ext.android.get
import org.koin.android.ext.koin.androidContext
import org.koin.android.ext.koin.androidLogger
import org.koin.core.context.startKoin
import java.io.File

class ThrymApplication : android.app.Application() {
    /** Work that belongs to the process, not to a screen. */
    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Outside Koin, so that it also reports a crash while Koin or the database starts. */
    val crashReports by lazy {
        CrashReports(
            file = File(noBackupFilesDir, "crash-report.txt"),
            environment = reportEnvironment(BuildInfo(BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE))
        )
    }

    override fun onCreate() {
        crashReports.install()
        super.onCreate()
        startKoin {
            androidLogger()
            androidContext(this@ThrymApplication)
            modules(appModule)
        }

        TrainingReminderNotifier.ensureChannel(this)
        RestTimerNotificationChannels.ensure(this)
        upgradeBuiltInCatalog()
        saveCopyAfterDatabaseUpgrade()
        saveFirstSafetyCopy()
        get<AutomaticFolderBackup>().onAppStart()
        reconcileLockScreenRest()
    }

    /**
     * The rest on the lock screen belongs to the running workout: after a cold start, and
     * whenever the workout ends or is discarded anywhere in the app, a rest of another or no
     * workout is removed. The rest of the running workout is shown anew at start (notification
     * and alarm may be gone after a restart) and follows the switch, also while no workout
     * screen is open.
     */
    private fun reconcileLockScreenRest() {
        val lockScreen = get<RestTimerLockScreen>()
        val workouts = get<WorkoutRepository>()
        val preferences = get<AppPreferencesRepository>()
        applicationScope.launch {
            combine(
                workouts.observeActiveSession().map { it?.id }.distinctUntilChanged(),
                preferences.preferences.map { it.lockScreenRestTimerEnabled }.distinctUntilChanged()
            ) { activeSessionId, _ -> activeSessionId }
                .catch { error -> AppLogger.w(TAG, "Aktives Training nicht lesbar: ${error.message}", error) }
                .collect { activeSessionId -> lockScreen.reconcile(activeSessionId) }
        }
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        // Keeps the channel name in the system settings in the current app language.
        TrainingReminderNotifier.ensureChannel(this)
        RestTimerNotificationChannels.ensure(this)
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

    /**
     * The raw copy from before a database upgrade is for emergencies only. This one, saved right
     * after it, is listed in the settings and can be restored.
     */
    private fun saveCopyAfterDatabaseUpgrade() {
        val safeguard = get<DatabaseSafeguard>()
        val backups = get<BackupRepository>()
        applicationScope.launch {
            safeguard.upgraded.first { it }
            runCatching { backups.saveSafetyCopy(SafetyCopyKind.BEFORE_UPGRADE) }
                .onFailure { error -> AppLogger.e(TAG, "Safety copy after the database upgrade failed", error) }
        }
    }

    /** For data from before there were copies: they need not wait for the next workout. */
    private fun saveFirstSafetyCopy() {
        val backups = get<BackupRepository>()
        applicationScope.launch {
            runCatching {
                if (backups.safetyCopies().none { it.workoutCount > 0 }) backups.saveSafetyCopy(SafetyCopyKind.DAILY)
            }.onFailure { error -> AppLogger.e(TAG, "First safety copy failed", error) }
        }
    }

    private companion object {
        const val TAG = "ThrymApplication"
    }
}
