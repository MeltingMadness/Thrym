package com.thrym.app.presentation.settings

import android.app.AlarmManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.thrym.app.domain.util.AppLogger
import com.thrym.app.presentation.theme.ThrymInteractiveColors
import com.thrym.core.designsystem.R

/**
 * From Android 14 exact alarms ("Alarms & reminders") are off for new installs and only the user
 * can allow them. Without them the end-of-rest signal of the lock-screen rest can come minutes
 * late. The hint shows while they are off and links to the system page; after the return the app
 * schedules the running rest's alarm anew (`MainActivity.onResume`). No `USE_EXACT_ALARM` and no
 * foreground service: Play allows those only for alarm clock and calendar apps.
 */
@Composable
internal fun ExactRestAlarmHint() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
    val context = LocalContext.current
    val alarms = remember(context) { context.getSystemService(AlarmManager::class.java) } ?: return
    var allowed by remember { mutableStateOf(alarms.canScheduleExactAlarms()) }
    LifecycleResumeEffect(alarms) {
        allowed = alarms.canScheduleExactAlarms()
        onPauseOrDispose { }
    }
    if (allowed) return
    Column(modifier = Modifier.fillMaxWidth().testTag(EXACT_REST_ALARM_HINT_TAG)) {
        Text(
            text = stringResource(id = R.string.settings_exact_rest_alarm_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        TextButton(
            onClick = {
                val intent = Intent(
                    Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                    Uri.fromParts("package", context.packageName, null)
                )
                try {
                    context.startActivity(intent)
                } catch (e: ActivityNotFoundException) {
                    AppLogger.w("Settings", "Seite für exakte Wecker fehlt: ${e.message}", e)
                }
            },
            colors = ThrymInteractiveColors.textButton()
        ) {
            Text(stringResource(id = R.string.settings_exact_rest_alarm_allow))
        }
    }
}

internal const val EXACT_REST_ALARM_HINT_TAG = "settings_exact_rest_alarm_hint"
