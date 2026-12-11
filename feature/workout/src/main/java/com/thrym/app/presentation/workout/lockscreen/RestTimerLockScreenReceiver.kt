package com.thrym.app.presentation.workout.lockscreen

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.thrym.app.domain.util.AppLogger
import com.thrym.shared.workout.LockScreenRestTimerRules
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/** Buttons of the lock-screen rest (−15 s, +30 s, Überspringen) and its end-of-rest alarm. */
class RestTimerLockScreenReceiver : BroadcastReceiver(), KoinComponent {
    private val lockScreen: RestTimerLockScreen by inject()

    override fun onReceive(context: Context, intent: Intent) {
        val sessionId = intent.getLongExtra(RestTimerLockScreenIntents.EXTRA_SESSION_ID, -1L)
        val key = intent.getStringExtra(RestTimerLockScreenIntents.EXTRA_KEY) ?: return
        if (sessionId <= 0L) return
        val pending = goAsync()
        scope.launch {
            try {
                when (intent.action) {
                    RestTimerLockScreenIntents.ACTION_SHORTEN -> lockScreen.onCommand(
                        RestTimerLockScreenCommand.Adjust(sessionId, key, LockScreenRestTimerRules.SHORTEN_SECONDS)
                    )
                    RestTimerLockScreenIntents.ACTION_EXTEND -> lockScreen.onCommand(
                        RestTimerLockScreenCommand.Adjust(sessionId, key, LockScreenRestTimerRules.EXTEND_SECONDS)
                    )
                    RestTimerLockScreenIntents.ACTION_SKIP -> lockScreen.onCommand(
                        RestTimerLockScreenCommand.Skip(sessionId, key)
                    )
                    RestTimerLockScreenIntents.ACTION_END -> lockScreen.onEndAlarm(sessionId)
                }
            } catch (e: Exception) {
                AppLogger.w("RestTimerLockScreen", "Pausentimer-Aktion fehlgeschlagen: ${e.message}", e)
            } finally {
                pending.finish()
            }
        }
    }

    private companion object {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }
}
