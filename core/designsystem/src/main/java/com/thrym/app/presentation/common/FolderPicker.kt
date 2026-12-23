package com.thrym.app.presentation.common

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable

/**
 * Opens the system's folder picker for the automatic backup. [onPicked] gets the tree URI;
 * [onUnavailable] is for the rare devices that have no such picker.
 */
@Composable
fun rememberBackupFolderPicker(onPicked: (String) -> Unit, onUnavailable: () -> Unit): () -> Unit {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) onPicked(uri.toString())
    }
    return {
        try {
            launcher.launch(null)
        } catch (_: ActivityNotFoundException) {
            onUnavailable()
        }
    }
}
