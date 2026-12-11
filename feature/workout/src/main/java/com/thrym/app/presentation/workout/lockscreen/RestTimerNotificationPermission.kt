package com.thrym.app.presentation.workout.lockscreen

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

/**
 * Asks for the notification permission (Android 13+) when the first rest timer starts, not at
 * app start: then it is clear what the notification is for. Asked once; afterwards the
 * system settings decide.
 */
@Composable
internal fun RequestRestTimerNotificationPermission(
    restRunning: Boolean,
    lockScreenEnabled: Boolean,
    onAnswered: () -> Unit
) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    val context = LocalContext.current
    val answered by rememberUpdatedState(onAnswered)
    // The rest that started with the question shows once it is allowed.
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { answered() }
    LaunchedEffect(restRunning, lockScreenEnabled) {
        if (!restRunning || !lockScreenEnabled) return@LaunchedEffect
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        val preferences = context.getSharedPreferences(PREFERENCES_FILE, Context.MODE_PRIVATE)
        if (granted || preferences.getBoolean(KEY_ASKED, false)) return@LaunchedEffect
        preferences.edit { putBoolean(KEY_ASKED, true) }
        launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}

/**
 * Tells the lock-screen rest whether the workout screen is on screen (started): only then does it
 * give the end-of-rest feedback itself.
 */
@Composable
internal fun ReportWorkoutScreenVisibility(onVisibleChange: (Boolean) -> Unit) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val report by rememberUpdatedState(onVisibleChange)
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> report(true)
                Lifecycle.Event.ON_STOP -> report(false)
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            report(false)
        }
    }
}

private const val PREFERENCES_FILE = "rest_timer_lock_screen"
private const val KEY_ASKED = "notification_permission_asked"
