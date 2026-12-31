package com.lume.app.ui.components

import android.text.format.DateUtils
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.lume.app.R
import java.util.Calendar

/** Midnight (local time) of the day containing [time]. */
internal fun startOfDay(time: Long): Long = Calendar.getInstance().run {
    timeInMillis = time
    set(Calendar.HOUR_OF_DAY, 0)
    set(Calendar.MINUTE, 0)
    set(Calendar.SECOND, 0)
    set(Calendar.MILLISECOND, 0)
    timeInMillis
}

/** "Today", "Yesterday", or a short formatted date (omitting the current year). */
@Composable
internal fun dayLabel(day: Long): String {
    val today = startOfDay(System.currentTimeMillis())
    return when {
        day == today -> stringResource(R.string.updates_today)
        today - day in 1..DateUtils.DAY_IN_MILLIS + DateUtils.HOUR_IN_MILLIS -> stringResource(R.string.updates_yesterday)
        else -> DateUtils.formatDateTime(
            LocalContext.current,
            day,
            DateUtils.FORMAT_SHOW_DATE or (if (Calendar.getInstance().get(Calendar.YEAR) == yearOf(day)) DateUtils.FORMAT_NO_YEAR else 0),
        )
    }
}

/** Short localized time of day (e.g. "14:30" or "2:30 PM"). */
@Composable
internal fun formatTimeOfDay(time: Long): String =
    DateUtils.formatDateTime(LocalContext.current, time, DateUtils.FORMAT_SHOW_TIME)

private fun yearOf(time: Long): Int = Calendar.getInstance().run {
    timeInMillis = time
    get(Calendar.YEAR)
}
