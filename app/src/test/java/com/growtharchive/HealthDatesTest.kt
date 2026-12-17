package com.growtharchive

import com.growtharchive.data.bedtimeForWake
import com.growtharchive.data.nextPeriodStart
import java.time.LocalDate
import java.time.LocalTime
import org.junit.Assert.*
import org.junit.Test

class HealthDatesTest {
    private val day = LocalDate.of(2026, 1, 1)

    @Test fun sleepAcrossMidnightAndNewYear() {
        val wake = day.atTime(7, 30)
        for (time in listOf(LocalTime.MIDNIGHT, LocalTime.of(1, 15), wake.toLocalTime())) {
            assertEquals(day.atTime(time), bedtimeForWake(wake, time))
        }
        assertEquals(day.minusDays(1).atTime(23, 45), bedtimeForWake(wake, LocalTime.of(23, 45)))
    }

    @Test fun estimateUsesOnlyDistinctKnownStartsAndResistsOneMissedCycle() {
        val starts = listOf(0L, 0L, 28L, 57L, 119L, 180L).map(day::plusDays).reversed()
        assertNull(nextPeriodStart(starts, day.plusDays(27)))
        assertEquals(day.plusDays(56), nextPeriodStart(starts, day.plusDays(28)))
        assertEquals(day.plusDays(148), nextPeriodStart(starts, day.plusDays(119)))
    }
}
