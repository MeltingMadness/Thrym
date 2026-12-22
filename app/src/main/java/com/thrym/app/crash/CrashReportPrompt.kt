package com.thrym.app.crash

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.window.DialogProperties
import com.thrym.app.presentation.common.ReportDialog
import com.thrym.core.designsystem.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Asks once after a crash whether the user wants to see the report. During a workout it stays
 * quiet and keeps the report for a later start.
 */
@Composable
fun CrashReportPrompt(crashReports: CrashReports, isWorkoutRunning: suspend () -> Boolean) {
    var report by rememberSaveable { mutableStateOf<String?>(null) }
    var showsText by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(crashReports) {
        if (report == null && !isWorkoutRunning()) {
            report = withContext(Dispatchers.IO) { crashReports.take() }
        }
    }

    val text = report ?: return
    val close = {
        report = null
        showsText = false
    }
    if (showsText) {
        ReportDialog(
            subject = stringResource(R.string.report_crash_subject, stringResource(R.string.app_name)),
            text = text,
            dismissLabel = stringResource(R.string.report_discard),
            onClose = close
        )
    } else {
        AlertDialog(
            onDismissRequest = close,
            properties = DialogProperties(dismissOnClickOutside = false),
            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            title = { Text(stringResource(R.string.report_crash_title)) },
            text = { Text(stringResource(R.string.report_crash_message)) },
            confirmButton = {
                TextButton(onClick = { showsText = true }) { Text(stringResource(R.string.report_view)) }
            },
            dismissButton = {
                TextButton(onClick = close) { Text(stringResource(R.string.report_discard)) }
            }
        )
    }
}
