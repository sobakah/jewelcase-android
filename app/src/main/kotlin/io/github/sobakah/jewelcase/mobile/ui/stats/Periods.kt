package io.github.sobakah.jewelcase.mobile.ui.stats

import java.time.Instant
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The statistics' periods (Jewelcase's `statistics-period`). */
enum class StatsPeriod(val key: String) {
    Week("week"),
    Month("month"),
    Year("year"),
    All("all");

    companion object {
        fun fromKey(key: String?) = entries.firstOrNull { it.key == key } ?: Month
    }
}

/** A stretch of the timeline: start and end (Unix seconds), its label under the bars (may be empty), its name. */
data class Bucket(val start: Long, val end: Long, val label: String, val name: String)

/** How a day is written: its name in full, and under a bar (`DateTimeFormatter` patterns, one per language). */
data class DayPatterns(val long: String = "EEEE, d MMMM", val short: String = "d MMM")

/**
 * The period's buckets, oldest first (Jewelcase's `buckets` in `widgets/statistics.rs`): the
 * last 7 or 30 days, the last 12 months, or everything logged by month (up to three years, by
 * year beyond). The first bucket starts the period; the period before is as long.
 */
fun buckets(
    period: StatsPeriod,
    now: ZonedDateTime,
    firstPlay: Long?,
    locale: Locale,
    patterns: DayPatterns = DayPatterns()
): List<Bucket> {
    val zone = now.zone
    val today = now.toLocalDate()
    fun start(day: LocalDate) = day.atStartOfDay(zone).toEpochSecond()
    fun format(day: LocalDate, pattern: String) = day.format(DateTimeFormatter.ofPattern(pattern, locale))
    fun days(count: Int, label: (LocalDate, Int) -> String) = (0 until count).map { i ->
        val day = today.minusDays((count - 1 - i).toLong())
        Bucket(start(day), start(day.plusDays(1)), label(day, i), format(day, patterns.long))
    }
    val monthStart = today.withDayOfMonth(1)
    fun months(count: Int, label: (LocalDate, Int) -> String) = (0 until count).map { i ->
        val month = monthStart.minusMonths((count - 1 - i).toLong())
        Bucket(start(month), start(month.plusMonths(1)), label(month, i), format(month, "MMMM yyyy"))
    }
    return when (period) {
        StatsPeriod.Week -> days(7) { day, _ -> format(day, "EEE") }

        // Every seventh day named.
        StatsPeriod.Month -> days(30) { day, i -> if (i % 7 == 0) format(day, patterns.short) else "" }

        StatsPeriod.Year -> months(12) { month, _ -> format(month, "MMM") }

        StatsPeriod.All -> {
            val first = firstPlay?.let { Instant.ofEpochSecond(it).atZone(zone).toLocalDate() } ?: today
            val count = (today.year - first.year) * 12 + today.monthValue - first.monthValue + 1
            if (count <= MAX_MONTHS) {
                val shown = count.coerceAtLeast(1)
                val every = (shown + 5) / 6
                months(shown) { month, i -> if (i % every == 0) format(month, "MMM yy") else "" }
            } else {
                (first.year..today.year).map { year ->
                    val begin = LocalDate.of(year, 1, 1)
                    Bucket(start(begin), start(begin.plusYears(1)), year.toString(), year.toString())
                }
            }
        }
    }
}

/** All Time shows months up to three years, years beyond. */
private const val MAX_MONTHS = 36
