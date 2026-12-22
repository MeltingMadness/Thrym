package com.thrym.app.presentation.common

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.thrym.app.domain.util.BuildInfo
import com.thrym.app.presentation.theme.thrymDimens
import com.thrym.core.designsystem.R
import com.thrym.shared.report.ReportEnvironment
import com.thrym.shared.report.ReportText

/** App version, system version and device model, as crash and problem reports name them. */
fun Context.reportEnvironment(buildInfo: BuildInfo) = ReportEnvironment(
    app = "${getString(R.string.app_name)} ${buildInfo.versionName} (${buildInfo.versionCode})",
    system = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
    device = "${Build.MANUFACTURER} ${Build.MODEL}"
)

/**
 * Shows the whole [text] of a report. Sending opens the mail app with it; nothing leaves the
 * device before the user sends that mail. Without a mail app the text can be copied instead.
 */
@Composable
fun ReportDialog(
    subject: String,
    text: String,
    dismissLabel: String,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    var noMailApp by remember { mutableStateOf(false) }
    var copied by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onClose,
        properties = DialogProperties(dismissOnClickOutside = false),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        title = { Text(stringResource(R.string.report_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(thrymDimens.spacingSm)) {
                SelectionContainer(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    Text(
                        text = text,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        modifier = Modifier.testTag("report_text")
                    )
                }
                Text(
                    text = stringResource(
                        if (noMailApp) R.string.report_no_mail_app else R.string.report_send_hint,
                        ReportText.RECIPIENT
                    ),
                    style = MaterialTheme.typography.bodySmall
                )
            }
        },
        confirmButton = {
            if (noMailApp) {
                TextButton(onClick = { context.copyReport(subject, text); copied = true }) {
                    Text(stringResource(if (copied) R.string.report_copied else R.string.report_copy))
                }
            } else {
                TextButton(
                    onClick = { if (context.openReportMail(subject, text)) onClose() else noMailApp = true }
                ) {
                    Text(stringResource(R.string.report_send))
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onClose) { Text(dismissLabel) }
        }
    )
}

/**
 * The mail apps to choose from. Subject and text are also extras, for apps that ignore the fields
 * of the address. The recipient is not: Gmail would add it a second time.
 */
fun reportMailIntent(subject: String, text: String): Intent =
    Intent(Intent.ACTION_SENDTO, Uri.parse(ReportText.mailtoUri(subject, text)))
        .putExtra(Intent.EXTRA_SUBJECT, subject)
        .putExtra(Intent.EXTRA_TEXT, text)

private fun Context.openReportMail(subject: String, text: String): Boolean = try {
    startActivity(reportMailIntent(subject, text))
    true
} catch (_: ActivityNotFoundException) {
    false
}

private fun Context.copyReport(subject: String, text: String) {
    getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(subject, text))
}
