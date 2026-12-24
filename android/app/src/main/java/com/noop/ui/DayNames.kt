package com.noop.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.noop.R
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlinx.coroutines.delay

/** Today, Yesterday or Tomorrow in the app's language; any other day by its date. */
@Composable
internal fun dayName(day: LocalDate, today: LocalDate = logicalDayNow()): String = when (ChronoUnit.DAYS.between(today, day)) {
    0L -> uiString(R.string.today_day_today)
    -1L -> uiString(R.string.today_day_yesterday)
    1L -> uiString(R.string.tuup_tomorrow)
    else -> day.format(DateTimeFormatter.ofPattern("EEE, d MMM", Locale.getDefault())).replace(".", "")
}

/** How many times the person left the app since it started, so a screen can tell a return from a tab change. */
internal object AppVisits {
    var timesLeft by mutableIntStateOf(0)
        private set

    fun left() { timesLeft++ }
}

/** The current minute, moving only while the app is on screen. */
@Composable
internal fun rememberMinute(): State<Long> {
    val owner = LocalLifecycleOwner.current
    return produceState(System.currentTimeMillis() / 60_000, owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                value = System.currentTimeMillis() / 60_000
                delay(60_000 - System.currentTimeMillis() % 60_000)
            }
        }
    }
}
