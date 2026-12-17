package com.growtharchive.data

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import kotlin.math.roundToLong

internal val periodMarkers = listOf("开始", "经期中", "结束")

internal fun bedtimeForWake(wake: LocalDateTime, time: LocalTime): LocalDateTime {
    val day = if (time > wake.toLocalTime()) wake.toLocalDate().minusDays(1) else wake.toLocalDate()
    return day.atTime(time)
}

internal fun nextPeriodStart(starts: List<LocalDate>, asOf: LocalDate): LocalDate? {
    val recent = starts.filter { it <= asOf }.distinct().sorted().takeLast(7)
    val intervals = recent.zipWithNext { a, b -> ChronoUnit.DAYS.between(a, b) }.sorted()
    if (intervals.isEmpty()) return null
    val middle = intervals.size / 2
    val typical = (intervals[middle] + intervals[(intervals.size - 1) / 2]) / 2.0
    return recent.last().plusDays(typical.roundToLong())
}
