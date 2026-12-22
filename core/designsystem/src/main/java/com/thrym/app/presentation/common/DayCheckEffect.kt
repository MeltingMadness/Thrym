package com.thrym.app.presentation.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay

private const val DAY_CHECK_INTERVAL_MS = 60_000L

/**
 * Runs [onCheck] each time the screen is resumed and once a minute while it stays in front, so
 * that it notices a new calendar day also when nothing else changes. See `CurrentDay`.
 */
@Composable
fun DayCheckEffect(onCheck: () -> Unit) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentOnCheck by rememberUpdatedState(onCheck)
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                currentOnCheck()
                delay(DAY_CHECK_INTERVAL_MS)
            }
        }
    }
}
