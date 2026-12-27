package ru.kuzmin.hanzi.training

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

class StatisticsPeriods(val now: Long, val zone: ZoneId = ZoneId.systemDefault()) {
    val today: LocalDate = date(now)
    val tomorrowStart: Long get() = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
    val dayAfterTomorrowStart: Long get() = today.plusDays(2).atStartOfDay(zone).toInstant().toEpochMilli()
    fun date(timestamp: Long): LocalDate = Instant.ofEpochMilli(timestamp).atZone(zone).toLocalDate()
    fun dayStart(timestamp: Long): Long = date(timestamp).atStartOfDay(zone).toInstant().toEpochMilli()
    fun start(days: Int): Long = today.minusDays(days - 1L).atStartOfDay(zone).toInstant().toEpochMilli()
    fun daysSince(timestamp: Long): Int = (ChronoUnit.DAYS.between(date(timestamp), today) + 1).coerceIn(1, Int.MAX_VALUE.toLong()).toInt()
}
