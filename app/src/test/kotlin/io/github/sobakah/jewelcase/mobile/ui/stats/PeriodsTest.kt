package io.github.sobakah.jewelcase.mobile.ui.stats

import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

/** The statistics' periods, as on the desktop. */
class PeriodsTest {
    private val zone = ZoneId.of("Europe/Berlin")
    private val now = ZonedDateTime.of(2026, 11, 23, 15, 30, 0, 0, zone)
    private fun at(y: Int, m: Int, d: Int) = ZonedDateTime.of(y, m, d, 0, 0, 0, 0, zone).toEpochSecond()

    @Test
    fun daysMonthsAndYears() {
        val week = buckets(StatsPeriod.Week, now, null, Locale.UK)
        assertEquals(7, week.size)
        assertEquals(at(2026, 11, 17), week.first().start)
        assertEquals(at(2026, 11, 24), week.last().end)
        assertEquals("Mon", week.last().label)
        assertEquals("Monday, 23 November", week.last().name)

        val month = buckets(StatsPeriod.Month, now, null, Locale.UK)
        assertEquals(30, month.size)
        assertEquals(listOf(true, false), month.take(2).map { it.label.isNotEmpty() })

        val year = buckets(StatsPeriod.Year, now, null, Locale.UK)
        assertEquals(12, year.size)
        assertEquals(at(2025, 12, 1), year.first().start)
        assertEquals("November 2026", year.last().name)
        // A daylight saving change inside a day keeps the days whole: 25 October 2026 has 25 hours.
        val october = buckets(StatsPeriod.Month, ZonedDateTime.of(2026, 10, 26, 12, 0, 0, 0, zone), null, Locale.UK)
        assertEquals(25 * 3600L, october.first { it.name == "Sunday, 25 October" }.let { it.end - it.start })
    }

    @Test
    fun allTimeByMonthUpToThreeYearsThenByYear() {
        assertEquals(1, buckets(StatsPeriod.All, now, null, Locale.UK).size)
        val months = buckets(StatsPeriod.All, now, at(2024, 1, 15), Locale.UK)
        assertEquals(35, months.size)
        assertEquals(at(2024, 1, 1), months.first().start)
        val years = buckets(StatsPeriod.All, now, at(2022, 5, 1), Locale.UK)
        assertEquals(listOf("2022", "2023", "2024", "2025", "2026"), years.map { it.label })
    }

    @Test
    fun daysAreWrittenAsTheLanguageDoes() {
        val month = buckets(StatsPeriod.Month, now, null, Locale.GERMANY, DayPatterns("EEEE, d. MMMM", "d. MMM"))
        assertEquals("Montag, 23. November", month.last().name)
        assertEquals("25. Okt.", month.first().label)
    }
}
