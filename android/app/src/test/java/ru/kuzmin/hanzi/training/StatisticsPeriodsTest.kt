package ru.kuzmin.hanzi.training

import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class StatisticsPeriodsTest {
    @Test fun moscowDayStartsAtLocalMidnightRatherThanUtc() {
        val periods = StatisticsPeriods(Instant.parse("2026-12-05T21:30:00Z").toEpochMilli(), ZoneId.of("Europe/Moscow"))
        assertEquals(Instant.parse("2026-12-05T21:00:00Z").toEpochMilli(), periods.start(1))
        assertEquals(Instant.parse("2026-11-06T21:00:00Z").toEpochMilli(), periods.start(30))
        assertEquals(2, periods.daysSince(Instant.parse("2026-12-05T20:59:59Z").toEpochMilli()))
    }
    @Test fun calendarDaysHandleDaylightSavingTransitions() {
        val periods = StatisticsPeriods(Instant.parse("2026-03-09T12:00:00Z").toEpochMilli(), ZoneId.of("America/New_York"))
        assertEquals(23 * 60 * 60 * 1000L, periods.start(1) - periods.start(2))
        val spring = StatisticsPeriods(Instant.parse("2026-03-08T12:00:00Z").toEpochMilli(),ZoneId.of("America/New_York"))
        assertEquals(23 * 60 * 60 * 1000L,spring.tomorrowStart-spring.start(1))
        val autumn = StatisticsPeriods(Instant.parse("2026-11-01T12:00:00Z").toEpochMilli(),ZoneId.of("America/New_York"))
        assertEquals(25 * 60 * 60 * 1000L,autumn.tomorrowStart-autumn.start(1))
        assertEquals(2, periods.daysSince(periods.start(2)))
        assertEquals(1, periods.daysSince(periods.now + 86_400_000))
    }
}
