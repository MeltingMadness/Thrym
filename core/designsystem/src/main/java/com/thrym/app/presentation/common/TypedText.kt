package com.thrym.app.presentation.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay

/**
 * The text of a field whose value is kept in a ViewModel. The stored value comes back a moment
 * after the key; handed to the field directly, it would undo the keys typed in the meantime. The
 * field therefore shows [text], which follows the stored value only when something else changed it.
 */
@Stable
class TypedText internal constructor(private var stored: String, private val store: (String) -> Unit) {
    var text by mutableStateOf(stored)
        private set

    /** Reported to the ViewModel and not seen again yet, oldest first. */
    private val onTheWay = ArrayDeque<String>()

    fun type(new: String) {
        if (new == text) return
        text = new
        onTheWay.addLast(new)
        store(new)
    }

    internal fun onStored(new: String) {
        if (new == stored) return
        stored = new
        val echo = onTheWay.indexOf(new)
        when {
            new == text -> onTheWay.clear()
            echo >= 0 -> repeat(echo + 1) { onTheWay.removeFirst() }
            else -> showStored()
        }
    }

    /** The ViewModel had time to answer: what it did not take, for example during saving, goes away. */
    internal fun showStored() {
        onTheWay.clear()
        text = stored
    }
}

@Composable
fun rememberTypedText(stored: String, onStore: (String) -> Unit): TypedText {
    val currentOnStore by rememberUpdatedState(onStore)
    val typed = remember { TypedText(stored) { currentOnStore(it) } }
    LaunchedEffect(stored) { typed.onStored(stored) }
    LaunchedEffect(typed.text) {
        delay(ANSWER_MILLIS)
        typed.showStored()
    }
    return typed
}

private const val ANSWER_MILLIS = 1_000L
