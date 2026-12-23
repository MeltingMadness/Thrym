package com.thrym.app.presentation.settings

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.thrym.app.domain.util.BuildInfo
import com.thrym.app.presentation.common.ReportDialog
import com.thrym.app.presentation.common.ThrymTextField
import com.thrym.app.presentation.common.reportEnvironment
import com.thrym.core.designsystem.R
import com.thrym.shared.report.ReportText

/** The user's own words plus app version, system version and device model, as a mail. */
@Composable
internal fun ProblemReportForm(buildInfo: BuildInfo) {
    val context = LocalContext.current
    var summary by rememberSaveable { mutableStateOf("") }
    var details by rememberSaveable { mutableStateOf("") }
    var report by rememberSaveable { mutableStateOf<String?>(null) }

    ThrymTextField(
        value = summary,
        onValueChange = { summary = it },
        label = { Text(stringResource(R.string.report_problem_summary)) },
        modifier = Modifier
            .fillMaxWidth()
            .testTag("report_problem_summary"),
        singleLine = true
    )
    ThrymTextField(
        value = details,
        onValueChange = { details = it },
        label = { Text(stringResource(R.string.report_problem_details)) },
        modifier = Modifier.fillMaxWidth(),
        minLines = 3
    )
    Button(
        onClick = {
            report = ReportText.problem(
                context.reportEnvironment(buildInfo),
                System.currentTimeMillis(),
                summary,
                details
            )
        },
        enabled = summary.isNotBlank() || details.isNotBlank()
    ) {
        Text(stringResource(R.string.report_view))
    }

    report?.let { text ->
        ReportDialog(
            subject = stringResource(R.string.report_problem_subject, stringResource(R.string.app_name)),
            text = text,
            dismissLabel = stringResource(R.string.common_cancel),
            // The fields keep their text in case the mail is not sent after all.
            onClose = { report = null }
        )
    }
}
