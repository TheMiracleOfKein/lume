package com.lume.app.domain

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReleaseForecastTest {
    private val zone = ZoneOffset.UTC
    private fun at(date: String) = LocalDate.parse(date).atStartOfDay(zone).toInstant().toEpochMilli()
    private fun days(start: String, vararg offsets: Long) = offsets.map { at(start) + it * 86_400_000L }
    private fun forecast(dates: List<Long>, today: String) = ReleaseForecasts.forecast(dates, at(today) + 3_600_000L, zone)

    @Test
    fun weeklyTitleGetsWeekdayAndCountdown() {
        // Fridays: 2026-10-02 … 2026-11-06.
        val dates = days("2026-10-02", 0, 7, 14, 21, 28, 35)
        val f = forecast(dates, "2026-11-10") as ReleaseForecast.Expected
        assertEquals(DayOfWeek.FRIDAY, f.weekday)
        assertEquals(7, f.everyDays)
        assertEquals(3, f.inDays)
    }

    @Test
    fun bulkUploadsOnOneDayCountOnce() {
        val dates = days("2026-10-01", 0, 0, 0, 5, 10, 10, 15, 20)
        val f = forecast(dates, "2026-10-22") as ReleaseForecast.Expected
        assertEquals(5, f.everyDays)
        assertNull(f.weekday)
        assertEquals(4, f.inDays)
    }

    @Test
    fun irregularGapsSayNothing() {
        assertNull(forecast(days("2026-01-01", 0, 2, 30, 31, 60, 90, 91), "2026-04-05"))
    }

    @Test
    fun tooFewDatesSayNothing() {
        assertNull(forecast(days("2026-10-01", 0, 7, 14), "2026-10-16"))
    }

    @Test
    fun longSilenceIsHiatus() {
        val dates = days("2026-01-01", 0, 7, 14, 21)
        val f = forecast(dates, "2026-06-01")
        assertEquals(ReleaseForecast.Hiatus(130), f)
    }

    @Test
    fun hiatusNeedsAtLeastSixtyDays() {
        // Daily title, silent for 20 days: late, not on hiatus.
        val f = forecast(days("2026-10-01", 0, 1, 2, 3, 4), "2026-10-25") as ReleaseForecast.Expected
        assertEquals(-19, f.inDays)
    }

    @Test
    fun parsesCommonLabels() {
        assertEquals(at("2024-10-12"), ReleaseForecasts.parseDateLabel("2024-10-12", zone))
        assertEquals(at("2024-10-12"), ReleaseForecasts.parseDateLabel("2024-10-12T08:30:00Z", zone))
        assertEquals(at("2024-10-12"), ReleaseForecasts.parseDateLabel("12.10.2024", zone))
        assertEquals(at("2024-10-12"), ReleaseForecasts.parseDateLabel("Oct 12, 2024", zone))
        assertEquals(at("2024-10-02"), ReleaseForecasts.parseDateLabel("October 2, 2024", zone))
        assertNull(ReleaseForecasts.parseDateLabel("2 days ago", zone))
        assertNull(ReleaseForecasts.parseDateLabel(null, zone))
        assertNull(ReleaseForecasts.parseDateLabel("2024-13-45", zone))
    }

    @Test
    fun picksSourceDatesOrDiscoveredOnes() {
        val dated = (1..6).map { Chapter("$it", "Ch $it", "", dateLabel = "2026-10-0$it") }
        val discovered = listOf(1L, 2L)
        assertEquals(6, ReleaseForecasts.datesFor(dated, discovered, null, zone).size)
        val undated = (1..6).map { Chapter("$it", "Ch $it", "") }
        assertEquals(discovered, ReleaseForecasts.datesFor(undated, discovered, null, zone))
        assertEquals(emptyList<Long>(), ReleaseForecasts.datesFor(dated, discovered, "Completed", zone))
    }
}
