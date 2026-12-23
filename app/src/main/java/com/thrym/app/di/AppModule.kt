package com.thrym.app.di

import android.content.res.Configuration
import com.thrym.app.BuildConfig

import com.thrym.app.data.backup.AutomaticFolderBackup
import com.thrym.app.data.backup.BackupDocumentIo
import com.thrym.app.data.backup.ContentResolverBackupDocumentIo
import com.thrym.app.data.backup.DocumentTreeBackupFolder
import com.thrym.app.data.backup.FileRecoveryBackupStore
import com.thrym.app.data.backup.FinishedWorkoutBackup
import com.thrym.app.data.backup.RecoveryBackupStore
import com.thrym.app.data.backup.folderBackupDataStore
import com.thrym.app.data.catalog.BuiltInCatalogMaintenance
import com.thrym.app.data.catalog.SharedPreferencesCatalogVersionStore
import com.thrym.app.data.db.RoomTransactionRunner
import com.thrym.app.data.db.TransactionRunner
import com.thrym.app.data.local.DatabaseSafeguard
import com.thrym.app.data.local.ThrymDatabase
import com.thrym.app.data.local.dao.WorkoutSessionDao
import com.thrym.app.data.preferences.AppPreferencesRepositoryImpl
import com.thrym.app.data.preferences.OnboardingRepositoryImpl
import com.thrym.app.data.reminder.ReminderSchedulerImpl
import com.thrym.app.data.repository.BackupRepositoryImpl
import com.thrym.app.data.repository.DeloadRepositoryImpl
import com.thrym.app.data.repository.ExerciseRepositoryImpl
import com.thrym.app.data.repository.MetaTrainingPlanRepositoryImpl
import com.thrym.app.data.repository.GamificationRepositoryImpl
import com.thrym.app.data.repository.PlanTemplateRepositoryImpl
import com.thrym.app.data.repository.ProgressionRepositoryImpl
import com.thrym.app.data.repository.ReadinessProjectionSourceImpl
import com.thrym.app.data.repository.ReadinessRepositoryImpl
import com.thrym.app.data.repository.StatisticsRepositoryImpl
import com.thrym.app.data.repository.TrainingMaxRepositoryImpl
import com.thrym.app.data.repository.TrainingPlanRepositoryImpl
import com.thrym.app.data.repository.HighestCountedSetId
import com.thrym.app.data.repository.WorkoutRepositoryImpl
import com.thrym.app.domain.repository.AppPreferencesRepository
import com.thrym.app.domain.repository.BackupRepository
import com.thrym.app.domain.repository.DatabaseCare
import com.thrym.app.domain.repository.DeloadRepository
import com.thrym.app.domain.repository.ExerciseRepository
import com.thrym.app.domain.repository.FolderBackup
import com.thrym.app.domain.repository.MetaTrainingPlanRepository
import com.thrym.app.domain.repository.OnboardingRepository
import com.thrym.app.domain.repository.GamificationRepository
import com.thrym.app.domain.repository.PlanTemplateRepository
import com.thrym.app.domain.repository.ProgressionRepository
import com.thrym.app.domain.repository.ReadinessProjectionSource
import com.thrym.app.domain.repository.ReadinessRepository
import com.thrym.app.domain.repository.ReminderScheduler
import com.thrym.app.domain.repository.StatisticsRepository
import com.thrym.app.domain.repository.TrainingMaxRepository
import com.thrym.app.domain.repository.TrainingPlanRepository
import com.thrym.app.domain.repository.WorkoutRepository
import com.thrym.app.domain.progression.ProgressionEngine
import com.thrym.app.domain.util.BuildInfo
import com.thrym.app.presentation.common.BuiltInExerciseNames
import com.thrym.app.presentation.common.ResourcesUiStrings
import com.thrym.app.presentation.common.uiLocale
import com.thrym.app.presentation.dashboard.DashboardViewModel
import com.thrym.app.presentation.dashboard.FolderBackupCardViewModel
import com.thrym.app.presentation.exercises.ExerciseLibraryViewModel
import com.thrym.app.presentation.history.AchievementsViewModel
import com.thrym.app.presentation.history.WorkoutDetailViewModel
import com.thrym.app.presentation.history.WorkoutHistoryViewModel
import com.thrym.app.presentation.onboarding.OnboardingGate
import com.thrym.app.presentation.onboarding.OnboardingViewModel
import com.thrym.app.presentation.plans.MetaPlanEditorViewModel
import com.thrym.app.presentation.plans.MetaPlanListViewModel
import com.thrym.app.presentation.plans.PlanEditorViewModel
import com.thrym.app.presentation.plans.PlanTemplatePreviewViewModel
import com.thrym.app.presentation.plans.TrainingPlanListViewModel
import com.thrym.app.presentation.progression.ProgressionReviewViewModel
import com.thrym.app.presentation.settings.DamagedDataViewModel
import com.thrym.app.presentation.settings.ForeignImportViewModel
import com.thrym.app.presentation.settings.SettingsViewModel
import com.thrym.app.presentation.statistics.ExerciseStatsViewModel
import com.thrym.app.presentation.trainingmax.WorkoutStartFlowFactory
import com.thrym.app.presentation.workout.ActiveWorkoutViewModel
import com.thrym.app.presentation.workout.lockscreen.RestTimerLockScreen
import com.thrym.app.presentation.workout.lockscreen.RestTimerLockScreenPort
import com.thrym.app.presentation.workout.lockscreen.createRestTimerLockScreen
import com.thrym.shared.catalog.BuiltInCatalogVersionStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.viewModel
import org.koin.core.module.dsl.viewModelOf
import org.koin.core.qualifier.named
import org.koin.dsl.module

/** `Lazy<Map<String, String>>`: built-in names in every app language with their stored names. */
private val localizedBuiltInNames = named("localizedBuiltInNames")

val appModule = module {
    single<com.thrym.app.presentation.common.UiStrings> {
        val context = androidContext().applicationContext
        object : com.thrym.app.presentation.common.UiStrings {
            override fun get(resourceId: Int, vararg args: Any): String =
                context.getString(resourceId, *args)

            override fun getQuantity(resourceId: Int, quantity: Int, vararg args: Any): String =
                context.resources.getQuantityString(resourceId, quantity, *args)

            override val locale: java.util.Locale
                get() = context.resources.uiLocale()
        }
    }
    single { BuildInfo(BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE) }
    single { DatabaseSafeguard(androidContext()) }
    single<DatabaseCare> { get<DatabaseSafeguard>() }
    single { ThrymDatabase.create(androidContext(), get()) }
    single { get<ThrymDatabase>().exerciseDao() }
    single { get<ThrymDatabase>().workoutSessionDao() }
    single { get<ThrymDatabase>().workoutSetDao() }
    single { get<ThrymDatabase>().personalRecordDao() }
    single { get<ThrymDatabase>().trainingPlanDao() }
    single { get<ThrymDatabase>().metaTrainingPlanDao() }
    single { get<ThrymDatabase>().progressionDao() }
    single { get<ThrymDatabase>().readinessDataDao() }
    single { get<ThrymDatabase>().trainingMaxDao() }
    single<TransactionRunner> { RoomTransactionRunner(get()) }
    single<BackupDocumentIo> {
        ContentResolverBackupDocumentIo(androidContext())
    }
    single<RecoveryBackupStore> { FileRecoveryBackupStore(androidContext()) }
    single<BuiltInCatalogVersionStore> { SharedPreferencesCatalogVersionStore(androidContext()) }
    single { BuiltInCatalogMaintenance(transactionRunner = get(), exerciseDao = get(), versionStore = get()) }

    // The built-in names of every shipped language, not only the current one, so the duplicate
    // check and the import do not depend on the UI language.
    single(localizedBuiltInNames) {
        val context = androidContext().applicationContext
        lazy {
            BuiltInExerciseNames.canonicalNamesByLocalizedName(
                BuiltInExerciseNames.shippedLanguages.map { language ->
                    val configuration = Configuration(context.resources.configuration).apply { setLocale(language) }
                    ResourcesUiStrings(context.createConfigurationContext(configuration).resources)
                }
            )
        }
    }
    single<ExerciseRepository> {
        val names = get<Lazy<Map<String, String>>>(localizedBuiltInNames)
        ExerciseRepositoryImpl(get()) { names.value.keys }
    }
    // One instance for all three: the backup and progression repositories tell it about changes.
    single { HighestCountedSetId(get()) }
    single {
        val folderBackup = get<AutomaticFolderBackup>()
        FinishedWorkoutBackup(get(), CoroutineScope(SupervisorJob() + Dispatchers.IO), folderBackup::backUp)
    }
    single {
        AutomaticFolderBackup(
            folder = DocumentTreeBackupFolder(androidContext().contentResolver),
            settings = androidContext().folderBackupDataStore,
            // Only looked up when needed: the backup repository in turn reports imports to this.
            exportDocument = { get<BackupRepository>().exportDocument() },
            newestWorkoutEndMillis = { get<WorkoutSessionDao>().getNewestEndTime() },
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        )
    }
    single<FolderBackup> { get<AutomaticFolderBackup>() }
    single<WorkoutRepository> {
        val appPreferencesRepository = get<AppPreferencesRepository>()
        val finishedWorkoutBackup = get<FinishedWorkoutBackup>()
        WorkoutRepositoryImpl(
            get(), get(), get(), get(), get(), get(),
            // Set intentions are persisted through the readiness store inside the
            // same Room transaction as the set itself.
            get<ReadinessRepository>(),
            get<TrainingMaxRepositoryImpl>(),
            highestCountedSetId = get(),
            onWorkoutFinished = finishedWorkoutBackup::onWorkoutFinished
        ) {
            // Captured at session start so history keeps the deload context that was
            // in effect back then, instead of re-deriving it from the current switch.
            appPreferencesRepository.preferences.first().deloadMode
        }
    }
    single {
        val preferences = get<AppPreferencesRepository>().preferences
        TrainingMaxRepositoryImpl(
            database = get(),
            transactionRunner = get(),
            unitSystem = preferences.map { it.unitSystem },
            autoApplyIncreases = preferences.map { it.autoApplyProgression }
        )
    }
    single<TrainingMaxRepository> { get<TrainingMaxRepositoryImpl>() }
    single { WorkoutStartFlowFactory(get(), get(), get(), get(), get()) }
    single { ProgressionEngine() }
    single<ProgressionRepository> { ProgressionRepositoryImpl(get(), get(), get(), get(), get(), get(), highestCountedSetId = get()) }
    single<GamificationRepository> { GamificationRepositoryImpl(get(), get(), get(), get(), get()) }
    single<ReadinessRepository> { ReadinessRepositoryImpl(get(), get(), get()) }
    single<ReadinessProjectionSource> { ReadinessProjectionSourceImpl(get(), get()) }
    single<StatisticsRepository> { StatisticsRepositoryImpl(get(), get()) }
    single<DeloadRepository> { DeloadRepositoryImpl(get(), get(), get(), get()) }
    single<TrainingPlanRepository> { TrainingPlanRepositoryImpl(get(), get()) }
    single<MetaTrainingPlanRepository> { MetaTrainingPlanRepositoryImpl(get(), get()) }
    single<PlanTemplateRepository> { PlanTemplateRepositoryImpl(get(), get(), get(), get(), trainingMaxRepository = get()) }
    single<AppPreferencesRepository> { AppPreferencesRepositoryImpl(androidContext(), get()) }
    single<OnboardingRepository> { OnboardingRepositoryImpl(androidContext()) }
    single {
        val workoutRepository = get<WorkoutRepository>()
        val trainingPlanRepository = get<TrainingPlanRepository>()
        OnboardingGate(get()) {
            workoutRepository.getActiveSession() != null ||
                workoutRepository.getLastCompletedSession() != null ||
                trainingPlanRepository.getAllPlans().first().isNotEmpty()
        }
    }
    single<ReminderScheduler> { ReminderSchedulerImpl(androidContext()) }
    single { createRestTimerLockScreen(androidContext(), get()) }
    single<RestTimerLockScreenPort> { get<RestTimerLockScreen>() }
    single<BackupRepository> {
        BackupRepositoryImpl(
            transactionRunner = get(),
            documentIo = get(),
            recoveryStore = get(),
            exerciseDao = get(),
            workoutSessionDao = get(),
            workoutSetDao = get(),
            trainingPlanDao = get(),
            metaTrainingPlanDao = get(),
            personalRecordDao = get(),
            progressionDao = get(),
            readinessDataDao = get(),
            trainingMaxDao = get(),
            buildInfo = get(),
            highestCountedSetId = get(),
            onImported = get<AutomaticFolderBackup>()::backUp
        )
    }

    // ViewModels WITH SavedStateHandle — must use viewModelOf() so Koin
    // automatically provides SavedStateHandle from Navigation's CreationExtras
    viewModelOf(::ActiveWorkoutViewModel)
    viewModelOf(::WorkoutDetailViewModel)
    viewModelOf(::ExerciseStatsViewModel)
    viewModelOf(::PlanEditorViewModel)
    viewModelOf(::MetaPlanEditorViewModel)
    viewModelOf(::ProgressionReviewViewModel)

    // ViewModels WITHOUT SavedStateHandle — viewModelOf() for consistency
    viewModelOf(::ExerciseLibraryViewModel)
    viewModelOf(::DashboardViewModel)
    viewModelOf(::FolderBackupCardViewModel)
    viewModelOf(::WorkoutHistoryViewModel)
    viewModelOf(::AchievementsViewModel)
    viewModelOf(::TrainingPlanListViewModel)
    viewModelOf(::MetaPlanListViewModel)
    viewModelOf(::PlanTemplatePreviewViewModel)
    viewModelOf(::SettingsViewModel)
    viewModelOf(::DamagedDataViewModel)
    viewModel {
        val names = get<Lazy<Map<String, String>>>(localizedBuiltInNames)
        ForeignImportViewModel(get(), get(), get(), localizedBuiltInNames = { names.value })
    }
    viewModelOf(::OnboardingViewModel)
}
