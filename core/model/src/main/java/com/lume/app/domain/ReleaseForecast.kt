package com.lume.app.domain

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max

/** What a title's chapter dates say about the next one. */
sealed interface ReleaseForecast {
    /**
     * Chapters come at a steady pace. [inDays] is days from today to the expected next chapter
     * (0 = today, negative = it is late), [everyDays] the usual gap, [weekday] the usual day when
     * the title comes out weekly.
     */
    data class Expected(val inDays: Int, val everyDays: Int, val weekday: DayOfWeek?) : ReleaseForecast

    /** No chapter for much longer than usual: [days] since the last one. */
    data class Hiatus(val days: Int) : ReleaseForecast
}

/**
 * Release pace from chapter dates. Same-day chapters count once (a bulk upload is one release);
 * only the last [WINDOW] gaps count. Nothing is said when the gaps are irregular.
 */
object ReleaseForecasts {
    private const val WINDOW = 10
    private const val MIN_DAYS = 4
    private const val HIATUS_MIN_DAYS = 60

    fun forecast(dates: List<Long>, now: Long, zone: ZoneId = ZoneId.systemDefault()): ReleaseForecast? {
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val days = dates.asSequence()
            .map { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }
            .filter { !it.isAfter(today) }
            .distinct()
            .sorted()
            .toList()
            .takeLast(WINDOW + 1)
        if (days.size < MIN_DAYS) return null
        val gaps = days.zipWithNext { a, b -> (b.toEpochDay() - a.toEpochDay()).toInt() }
        val median = gaps.sorted().let { (it[(it.size - 1) / 2] + it[it.size / 2]) / 2 }.coerceAtLeast(1)
        val sinceLast = (today.toEpochDay() - days.last().toEpochDay()).toInt()
        if (sinceLast > max(3 * median, HIATUS_MIN_DAYS)) return ReleaseForecast.Hiatus(sinceLast)

        val tolerance = max(1, (median * 0.34).toInt())
        val steady = gaps.count { abs(it - median) <= tolerance }
        if (steady * 10 < gaps.size * 7) return null

        val weekday = if (median in 6..8) {
            days.groupingBy { it.dayOfWeek }.eachCount().maxByOrNull { it.value }
                ?.takeIf { it.value * 10 >= days.size * 7 }?.key
        } else {
            null
        }
        var next = days.last().plusDays(median.toLong())
        if (weekday != null) next = nearestWeekday(next, weekday)
        return ReleaseForecast.Expected(
            inDays = (next.toEpochDay() - today.toEpochDay()).toInt(),
            everyDays = median,
            weekday = weekday,
        )
    }

    /** The day of [weekday] within three days of [date]. */
    private fun nearestWeekday(date: LocalDate, weekday: DayOfWeek): LocalDate {
        val diff = (weekday.value - date.dayOfWeek.value + 7) % 7
        return if (diff <= 3) date.plusDays(diff.toLong()) else date.minusDays((7 - diff).toLong())
    }

    private val isoDate = Regex("""^(\d{4})-(\d{1,2})-(\d{1,2})""")
    private val dottedDate = Regex("""^(\d{1,2})[./](\d{1,2})[./](\d{4})""")
    private val englishFormats = listOf("MMM d, yyyy", "MMMM d, yyyy", "d MMM yyyy", "d MMMM yyyy")
        .map { DateTimeFormatter.ofPattern(it, Locale.ENGLISH) }

    /**
     * Epoch millis (start of day in [zone]) from a source's chapter date label: ISO dates
     * (`2024-10-12`, with or without time), `12.10.2024`, `Oct 12, 2024`. Relative labels
     * ("2 days ago") and anything else give null.
     */
    fun parseDateLabel(label: String?, zone: ZoneId = ZoneId.systemDefault()): Long? {
        val s = label?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val date = isoDate.find(s)?.destructured?.let { (y, m, d) -> dateOf(y, m, d) }
            ?: dottedDate.find(s)?.destructured?.let { (d, m, y) -> dateOf(y, m, d) }
            ?: englishFormats.firstNotNullOfOrNull { f -> runCatching { LocalDate.parse(s, f) }.getOrNull() }
            ?: return null
        return date.atStartOfDay(zone).toInstant().toEpochMilli()
    }

    private fun dateOf(y: String, m: String, d: String): LocalDate? =
        runCatching { LocalDate.of(y.toInt(), m.toInt(), d.toInt()) }.getOrNull()

    /**
     * The dates to forecast from: the source's own dates when most chapters have one, otherwise
     * when library checks first saw them ([discovered], may be empty). Completed titles get none.
     */
    fun datesFor(chapters: List<Chapter>, discovered: List<Long>, status: String?, zone: ZoneId = ZoneId.systemDefault()): List<Long> {
        if (isCompletedStatus(status)) return emptyList()
        val fromSource = chapters.mapNotNull { parseDateLabel(it.dateLabel, zone) }
        return when {
            fromSource.size >= MIN_DAYS && fromSource.size * 2 >= chapters.size -> fromSource
            discovered.size >= fromSource.size -> discovered
            else -> fromSource
        }
    }
}
