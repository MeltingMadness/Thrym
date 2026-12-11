package com.thrym.app

import android.Manifest
import android.os.Build
import androidx.test.runner.AndroidJUnitRunner

/**
 * Grants the notification permission before any test runs. Without it, the first rest timer of a
 * flow test asks for it (Android 13+), and the system dialog covers the app for the next tap.
 */
class ThrymTestRunner : AndroidJUnitRunner() {
    override fun onStart() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            uiAutomation.grantRuntimePermission(targetContext.packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
        super.onStart()
    }
}
