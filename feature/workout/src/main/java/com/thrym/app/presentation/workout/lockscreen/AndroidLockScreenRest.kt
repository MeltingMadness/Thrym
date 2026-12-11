package com.thrym.app.presentation.workout.lockscreen

import android.Manifest
import android.app.ActivityManager
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import com.thrym.app.domain.repository.AppPreferencesRepository
import com.thrym.app.domain.util.AppLogger
import com.thrym.app.presentation.workout.RestTimerUi
import com.thrym.app.presentation.workout.WorkoutExerciseKey
import com.thrym.app.presentation.workout.decodeRestTimerState
import com.thrym.app.presentation.workout.encodeRestTimerState
import com.thrym.feature.workout.R
import com.thrym.shared.workout.LockScreenRestTimerRules
import com.thrym.shared.workout.LockScreenRestTimerState

/** Intents between the lock-screen notification, its receiver and the app's activity. */
object RestTimerLockScreenIntents {
    /** Extra on the launch intent: open the running workout with this session id. */
    const val EXTRA_OPEN_SESSION_ID = "com.thrym.app.extra.OPEN_WORKOUT_SESSION_ID"
    const val EXTRA_OPEN_PLAN_ID = "com.thrym.app.extra.OPEN_WORKOUT_PLAN_ID"
    const val EXTRA_OPEN_META_PLAN_ID = "com.thrym.app.extra.OPEN_WORKOUT_META_PLAN_ID"

    internal const val ACTION_SHORTEN = "com.thrym.app.action.REST_SHORTEN"
    internal const val ACTION_EXTEND = "com.thrym.app.action.REST_EXTEND"
    internal const val ACTION_SKIP = "com.thrym.app.action.REST_SKIP"
    internal const val ACTION_END = "com.thrym.app.action.REST_END"
    internal const val EXTRA_SESSION_ID = "sessionId"
    internal const val EXTRA_KEY = "key"
}

/** Notification channels of the lock-screen rest; [ensure] keeps their names in the app language. */
object RestTimerNotificationChannels {
    /** The running rest: visible on the lock screen, silent. */
    const val RUNNING = "rest_timer"

    /** "Pause vorbei": sound and vibration. */
    const val FINISHED = "rest_timer_finished"

    fun ensure(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val running = NotificationChannel(
            RUNNING,
            context.getString(R.string.rest_lock_channel_name),
            // DEFAULT, not LOW: silent channels are hidden on many lock screens.
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = context.getString(R.string.rest_lock_channel_description)
            setSound(null, null)
            enableVibration(false)
            lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            setShowBadge(false)
        }
        val finished = NotificationChannel(
            FINISHED,
            context.getString(R.string.rest_lock_end_channel_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = context.getString(R.string.rest_lock_end_channel_description)
            setSound(
                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION),
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 250, 150, 250)
            lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            setShowBadge(false)
        }
        manager.createNotificationChannels(listOf(running, finished))
    }
}

internal class AndroidLockScreenRestPresenter(private val context: Context) : LockScreenRestPresenter {
    private val notifications = NotificationManagerCompat.from(context)

    override fun notificationsAllowed(): Boolean {
        val permitted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        return permitted && notifications.areNotificationsEnabled()
    }

    override fun isAppInForeground(): Boolean {
        val info = ActivityManager.RunningAppProcessInfo()
        ActivityManager.getMyMemoryState(info)
        return info.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
    }

    override fun show(state: LockScreenRestTimerState, snapshot: LockScreenRestSnapshot, nowMillis: Long) {
        RestTimerNotificationChannels.ensure(context)
        val builder = NotificationCompat.Builder(context, RestTimerNotificationChannels.RUNNING)
            .setSmallIcon(R.drawable.ic_stat_rest_timer)
            .setContentTitle(
                context.getString(
                    if (state.isCountdown) R.string.rest_lock_title_countdown else R.string.rest_lock_title_count_up
                )
            )
            .setContentText(nextSetText(state))
            .setCategory(NotificationCompat.CATEGORY_STOPWATCH)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(true)
            .setUsesChronometer(true)
            .setContentIntent(openWorkoutIntent(snapshot))
            // Android 16 shows it as a Live Update (status bar chip with the countdown) when allowed.
            .setRequestPromotedOngoing(true)
        val end = state.endEpochMillis
        if (end != null) {
            builder
                .setWhen(end)
                .setChronometerCountDown(true)
                // Goes away on its own at the end, also when the app process is frozen or gone.
                .setTimeoutAfter((end - nowMillis).coerceAtLeast(1L))
                .addAction(
                    0,
                    context.getString(R.string.workout_glass_pause_minus),
                    commandIntent(RestTimerLockScreenIntents.ACTION_SHORTEN, snapshot.sessionId, state.key)
                )
                .addAction(
                    0,
                    context.getString(R.string.workout_glass_pause_plus),
                    commandIntent(RestTimerLockScreenIntents.ACTION_EXTEND, snapshot.sessionId, state.key)
                )
        } else {
            builder.setWhen(state.startEpochMillis)
        }
        builder.addAction(
            0,
            context.getString(R.string.workout_glass_pause_skip_short),
            commandIntent(RestTimerLockScreenIntents.ACTION_SKIP, snapshot.sessionId, state.key)
        )
        post(RUNNING_NOTIFICATION_ID, builder)
    }

    override fun hide() {
        notifications.cancel(RUNNING_NOTIFICATION_ID)
    }

    override fun alertFinished(state: LockScreenRestTimerState, snapshot: LockScreenRestSnapshot) {
        RestTimerNotificationChannels.ensure(context)
        val builder = NotificationCompat.Builder(context, RestTimerNotificationChannels.FINISHED)
            .setSmallIcon(R.drawable.ic_stat_rest_timer)
            .setContentTitle(context.getString(R.string.rest_lock_title_finished))
            .setContentText(nextSetText(state))
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setDefaults(NotificationCompat.DEFAULT_SOUND or NotificationCompat.DEFAULT_VIBRATE)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .setTimeoutAfter(LockScreenRestTimerRules.FINISHED_VISIBLE_SECONDS * 1_000L)
            .setContentIntent(openWorkoutIntent(snapshot))
        post(FINISHED_NOTIFICATION_ID, builder)
    }

    override fun scheduleEnd(state: LockScreenRestTimerState, sessionId: Long) {
        val end = state.endEpochMillis ?: return
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return
        val intent = endIntent(sessionId, state.key)
        // Exact where allowed (Android 12/13 grant it, later only the user), otherwise the
        // system may deliver a little late; the countdown itself is always on time.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()) {
            alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, end, intent)
        } else {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, end, intent)
        }
    }

    override fun cancelEnd() {
        context.getSystemService(AlarmManager::class.java)?.cancel(endIntent(0L, ""))
    }

    private fun nextSetText(state: LockScreenRestTimerState): String =
        context.getString(R.string.rest_lock_next_set, state.exerciseName, state.nextSetNumber)

    private fun post(id: Int, builder: NotificationCompat.Builder) {
        val permitted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (!permitted || !notifications.areNotificationsEnabled()) return
        try {
            notifications.notify(id, builder.build())
        } catch (e: SecurityException) {
            AppLogger.w(TAG, "Pausentimer-Benachrichtigung nicht erlaubt: ${e.message}", e)
        }
    }

    private fun openWorkoutIntent(snapshot: LockScreenRestSnapshot): PendingIntent? {
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return null
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        launch.putExtra(RestTimerLockScreenIntents.EXTRA_OPEN_SESSION_ID, snapshot.sessionId)
        launch.putExtra(RestTimerLockScreenIntents.EXTRA_OPEN_PLAN_ID, snapshot.planId)
        launch.putExtra(RestTimerLockScreenIntents.EXTRA_OPEN_META_PLAN_ID, snapshot.metaPlanId)
        return PendingIntent.getActivity(
            context,
            OPEN_REQUEST_CODE,
            launch,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun commandIntent(action: String, sessionId: Long, key: String): PendingIntent {
        val intent = Intent(context, RestTimerLockScreenReceiver::class.java)
            .setAction(action)
            .putExtra(RestTimerLockScreenIntents.EXTRA_SESSION_ID, sessionId)
            .putExtra(RestTimerLockScreenIntents.EXTRA_KEY, key)
        return PendingIntent.getBroadcast(
            context,
            action.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    /** One alarm at a time: the request code and action stay the same, the extras change. */
    private fun endIntent(sessionId: Long, key: String): PendingIntent {
        val intent = Intent(context, RestTimerLockScreenReceiver::class.java)
            .setAction(RestTimerLockScreenIntents.ACTION_END)
            .putExtra(RestTimerLockScreenIntents.EXTRA_SESSION_ID, sessionId)
            .putExtra(RestTimerLockScreenIntents.EXTRA_KEY, key)
        return PendingIntent.getBroadcast(
            context,
            END_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    companion object {
        const val RUNNING_NOTIFICATION_ID = 2001
        const val FINISHED_NOTIFICATION_ID = 2002
        private const val OPEN_REQUEST_CODE = 2001
        private const val END_REQUEST_CODE = 2003
        private const val TAG = "RestTimerLockScreen"
    }
}

internal class SharedPreferencesLockScreenRestSnapshotStore(context: Context) : LockScreenRestSnapshotStore {
    private val preferences = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    override fun load(): LockScreenRestSnapshot? =
        LockScreenRestSnapshotCodec.decode(preferences.getString(KEY, null))

    override fun save(snapshot: LockScreenRestSnapshot?) {
        // commit: a broadcast may end and the process freeze right after this write.
        preferences.edit(commit = true) {
            if (snapshot == null) remove(KEY) else putString(KEY, LockScreenRestSnapshotCodec.encode(snapshot))
        }
    }

    private companion object {
        const val FILE = "rest_timer_lock_screen"
        const val KEY = "snapshot"
    }
}

/** Edits the rest timers the workout screen stores in the app preferences (`WorkoutRestTimerStore`). */
internal class AppPreferencesRestTimerEditor(
    private val preferences: AppPreferencesRepository
) : PersistedRestTimerEditor {
    override suspend fun edit(sessionId: Long, key: String, transform: (RestTimerUi) -> RestTimerUi?) {
        val exerciseKey = workoutExerciseKeyOf(key) ?: return
        val encoded = preferences.readRestTimerState(sessionId) ?: return
        val sessionStart = encoded.substringBefore('#').toLongOrNull() ?: return
        val timers = decodeRestTimerState(encoded, sessionStart)
        val timer = timers[exerciseKey] ?: return
        val updated = transform(timer)
        val result = if (updated == null) timers - exerciseKey else timers + (exerciseKey to updated)
        preferences.writeRestTimerState(
            sessionId = sessionId,
            encodedState = if (result.isEmpty()) null else encodeRestTimerState(result, sessionStart)
        )
    }
}

/** Inverse of `stableListKey()`: "planned-12" / "adhoc-7". */
internal fun workoutExerciseKeyOf(key: String): WorkoutExerciseKey? = when {
    key.startsWith("planned-") -> key.removePrefix("planned-").toLongOrNull()?.let { WorkoutExerciseKey.Planned(it) }
    key.startsWith("adhoc-") -> key.removePrefix("adhoc-").toLongOrNull()?.let { WorkoutExerciseKey.AdHoc(it) }
    else -> null
}

/** Builds the lock-screen rest of the app. */
fun createRestTimerLockScreen(context: Context, preferences: AppPreferencesRepository): RestTimerLockScreen =
    RestTimerLockScreen(
        presenter = AndroidLockScreenRestPresenter(context.applicationContext),
        store = SharedPreferencesLockScreenRestSnapshotStore(context.applicationContext),
        persistedTimers = AppPreferencesRestTimerEditor(preferences)
    )
