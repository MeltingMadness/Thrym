package com.thrym.app.presentation.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.thrym.app.presentation.common.ThrymScreenScaffold
import com.thrym.app.presentation.common.ThrymSurfaceCard
import com.thrym.app.presentation.common.ThrymSurfaceTone
import com.thrym.app.presentation.common.ThrymTopBar
import com.thrym.app.presentation.theme.ThrymInteractiveColors
import com.thrym.app.presentation.theme.thrymDimens
import com.thrym.feature.settings.R
import com.thrym.shared.licenses.OpenSourceComponent
import com.thrym.shared.licenses.OpenSourceLicense
import com.thrym.shared.licenses.OpenSourceLicenses
import com.thrym.core.designsystem.R as CoreR

/**
 * Thrym's own license with a link to the source code, the open-source components that ship in
 * the Android app ([OpenSourceLicenses.forAndroid]) and the full text of each license they use.
 * Shown in place of the settings, like the import review.
 */
@Composable
fun OpenSourceLicensesScreen(onBack: () -> Unit) {
    val dims = thrymDimens
    val uriHandler = LocalUriHandler.current
    val components = OpenSourceLicenses.forAndroid()
    val licenses = OpenSourceLicenses.licensesOf(components)
    val appName = stringResource(CoreR.string.app_name)

    BackHandler(onBack = onBack)

    ThrymScreenScaffold(
        modifier = Modifier.testTag("open_source_licenses"),
        topBar = {
            ThrymTopBar(
                title = { Text(stringResource(R.string.open_source_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(CoreR.string.nav_back)
                        )
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            verticalArrangement = Arrangement.spacedBy(dims.spacingSm),
            contentPadding = PaddingValues(dims.spacingMd)
        ) {
            item {
                ThrymSurfaceCard(modifier = Modifier.fillMaxWidth(), tone = ThrymSurfaceTone.ELEVATED) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(dims.spacingMd),
                        verticalArrangement = Arrangement.spacedBy(dims.spacingXs)
                    ) {
                        Text(
                            text = stringResource(R.string.open_source_intro, appName, OpenSourceLicenses.appLicense.title),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        TextButton(
                            onClick = { uriHandler.openUri(OpenSourceLicenses.SOURCE_CODE_URL) },
                            colors = ThrymInteractiveColors.textButton(),
                            modifier = Modifier.testTag("open_source_source_code")
                        ) {
                            Text(stringResource(R.string.open_source_source_code))
                        }
                    }
                }
            }
            item { SectionTitle(stringResource(R.string.open_source_components)) }
            items(components, key = { it.name }) { component ->
                ComponentRow(component)
            }
            item { SectionTitle(stringResource(R.string.open_source_licenses_section)) }
            items(licenses, key = { it.spdxId }) { license ->
                LicenseCard(license)
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .padding(top = thrymDimens.spacingSm)
            .semantics { heading() }
    )
}

@Composable
private fun ComponentRow(component: OpenSourceComponent) {
    val dims = thrymDimens
    ThrymSurfaceCard(modifier = Modifier.fillMaxWidth(), tone = ThrymSurfaceTone.MUTED) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(dims.spacingMd),
            verticalArrangement = Arrangement.spacedBy(dims.spacing2)
        ) {
            Text(
                text = component.name,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = stringResource(R.string.open_source_copyright, component.copyright),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = component.license.title,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = component.url,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun LicenseCard(license: OpenSourceLicense) {
    val dims = thrymDimens
    var expanded by rememberSaveable(license.spdxId) { mutableStateOf(false) }
    ThrymSurfaceCard(modifier = Modifier.fillMaxWidth(), tone = ThrymSurfaceTone.MUTED) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(dims.spacingMd),
            verticalArrangement = Arrangement.spacedBy(dims.spacingXs)
        ) {
            Text(
                text = license.title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold
            )
            TextButton(
                onClick = { expanded = !expanded },
                colors = ThrymInteractiveColors.textButton(),
                modifier = Modifier.testTag("open_source_toggle_${license.spdxId}")
            ) {
                Text(
                    stringResource(if (expanded) R.string.open_source_hide_text else R.string.open_source_show_text)
                )
            }
            if (expanded) {
                SelectionContainer {
                    Text(
                        text = license.text,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
