package com.lume.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.lume.app.R
import com.lume.app.domain.ReleaseForecast
import java.time.DayOfWeek

/** "Next chapter in ~3 days · usually on Fridays" or "No new chapters for 4 months (likely on hiatus)". */
@Composable
fun releaseForecastText(forecast: ReleaseForecast): String = when (forecast) {
    is ReleaseForecast.Hiatus -> (forecast.days / 30).coerceAtLeast(1).let {
        pluralStringResource(R.plurals.forecast_hiatus, it, it)
    }
    is ReleaseForecast.Expected -> {
        val next = when {
            forecast.inDays < 0 -> stringResource(R.string.forecast_late)
            forecast.inDays == 0 -> stringResource(R.string.forecast_next_today)
            forecast.inDays == 1 -> stringResource(R.string.forecast_next_tomorrow)
            else -> pluralStringResource(R.plurals.forecast_next_in, forecast.inDays, forecast.inDays)
        }
        val weekday = forecast.weekday
        val pace = when {
            weekday != null -> stringResource(weekdayString(weekday))
            forecast.everyDays == 1 -> stringResource(R.string.forecast_daily)
            else -> pluralStringResource(R.plurals.forecast_every, forecast.everyDays, forecast.everyDays)
        }
        stringResource(R.string.forecast_joined, next, pace)
    }
}

private fun weekdayString(day: DayOfWeek): Int = when (day) {
    DayOfWeek.MONDAY -> R.string.forecast_weekday_1
    DayOfWeek.TUESDAY -> R.string.forecast_weekday_2
    DayOfWeek.WEDNESDAY -> R.string.forecast_weekday_3
    DayOfWeek.THURSDAY -> R.string.forecast_weekday_4
    DayOfWeek.FRIDAY -> R.string.forecast_weekday_5
    DayOfWeek.SATURDAY -> R.string.forecast_weekday_6
    DayOfWeek.SUNDAY -> R.string.forecast_weekday_7
}
