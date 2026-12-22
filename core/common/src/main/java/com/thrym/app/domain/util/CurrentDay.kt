package com.thrym.app.domain.util

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * Today's date as an observable value.
 *
 * Whatever a view model derives from the date once ("3 days ago", the running week, the start of
 * a time filter) goes stale while the app stays open past midnight. It therefore observes [today],
 * and its screen calls [refresh] through `DayCheckEffect`.
 */
class CurrentDay(
    /** The clock; tests replace it to move to another day. */
    var clock: () -> LocalDate = { LocalDate.now() }
) {
    private val _today = MutableStateFlow(clock())
    val today: StateFlow<LocalDate> = _today.asStateFlow()

    /** Reads the clock; [today] emits only when the day really changed. */
    fun refresh(): LocalDate = clock().also { _today.value = it }
}

/** Calendar days from this point in time (epoch millis) until [today]. */
fun Long.daysAgo(today: LocalDate): Long =
    ChronoUnit.DAYS.between(Instant.ofEpochMilli(this).atZone(ZoneId.systemDefault()).toLocalDate(), today)
