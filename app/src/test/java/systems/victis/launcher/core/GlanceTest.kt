package systems.victis.launcher.core

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GlanceTest {
    private val today = LocalDate.parse("2026-12-13")

    @Test fun stepsLeftToTheGoal() {
        assertEquals(3500L, Glance.stepsLeft(3500, 7000))
        assertEquals(0L, Glance.stepsLeft(7000, 7000))
        assertEquals(0L, Glance.stepsLeft(9000, 7000))
        assertEquals(7000L, Glance.stepsLeft(0, 7000))
    }

    @Test fun reachedTheGoal() {
        assertFalse(Glance.reached(6999, 7000))
        assertTrue(Glance.reached(7000, 7000))
        assertFalse(Glance.reached(100, 0))
    }

    @Test fun noHistoryMeansNoRun() {
        assertEquals(0, Glance.daysInARow(emptyMap(), 7000, today))
    }

    @Test fun aRunThatIncludesToday() {
        val days = mapOf("2026-12-13" to 7100L, "2026-12-12" to 8000L, "2026-12-11" to 7000L, "2026-12-10" to 100L, "2026-12-09" to 9000L)
        assertEquals(3, Glance.daysInARow(days, 7000, today))
    }

    @Test fun anUnfinishedTodayDoesNotEndTheRun() {
        val days = mapOf("2026-12-13" to 1200L, "2026-12-12" to 8000L, "2026-12-11" to 7000L)
        assertEquals(2, Glance.daysInARow(days, 7000, today))
    }

    @Test fun aMissedYesterdayEndsTheRun() {
        val days = mapOf("2026-12-13" to 1200L, "2026-12-12" to 300L, "2026-12-11" to 9000L)
        assertEquals(0, Glance.daysInARow(days, 7000, today))
        assertEquals(1, Glance.daysInARow(days + ("2026-12-13" to 7000L), 7000, today))
    }

    @Test fun aDayWithNoReadingEndsTheRun() {
        val days = mapOf("2026-12-13" to 8000L, "2026-12-11" to 9000L)
        assertEquals(1, Glance.daysInARow(days, 7000, today))
    }

    @Test fun aRunAcrossTheNewYear() {
        val days = mapOf("2027-01-01" to 8000L, "2026-12-31" to 8000L, "2026-12-30" to 8000L)
        assertEquals(3, Glance.daysInARow(days, 7000, LocalDate.parse("2027-01-01")))
    }

    @Test fun aGoalOfZeroNeverLoopsForever() {
        assertEquals(0, Glance.daysInARow(mapOf("2026-12-13" to 5L), 0, today))
    }
}
