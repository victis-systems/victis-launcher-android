package systems.victis.launcher.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class SmartAlarmTest {
    private val zone = ZoneId.of("America/Los_Angeles")
    private fun at(day: Int, h: Int, m: Int) = ZonedDateTime.of(2026, 12, day, h, m, 0, 0, zone).toInstant().toEpochMilli()
    private val min = 60_000L

    @Test fun nextWakeIsTomorrowMorningFromTheEvening() {
        assertEquals(at(6, 7, 0), SmartAlarm.nextWake(at(5, 23, 10), 7, 0, zone))
    }

    @Test fun nextWakeIsLaterTodayAfterMidnight() {
        assertEquals(at(6, 7, 30), SmartAlarm.nextWake(at(6, 1, 0), 7, 30, zone))
    }

    @Test fun nextWakeAtExactlyNowIsTomorrow() {
        assertEquals(at(7, 7, 0), SmartAlarm.nextWake(at(6, 7, 0), 7, 0, zone))
    }

    @Test fun windowIsCapped() {
        val wake = at(6, 7, 0)
        assertEquals(wake - 30 * min, SmartAlarm.windowStart(wake, 30))
        assertEquals(wake - 60 * min, SmartAlarm.windowStart(wake, 500))
        assertEquals(wake, SmartAlarm.windowStart(wake, -5))
    }

    @Test fun movingInTheWindowWakesYou() {
        val start = at(5, 23, 0)
        val wake = at(6, 7, 0)
        val minutes = ((wake - start) / min).toInt()
        val counts = MutableList(minutes) { 0 }
        val now = wake - 12 * min
        counts[minutes - 12] = 2
        counts[minutes - 13] = 1
        assertTrue(SmartAlarm.shouldWake(now, wake, 30, start, counts))
    }

    @Test fun stillnessInTheWindowWaits() {
        val start = at(5, 23, 0)
        val wake = at(6, 7, 0)
        val minutes = ((wake - start) / min).toInt()
        val counts = MutableList(minutes) { 0 }
        counts[minutes - 12] = 2 // one small move is not enough
        assertFalse(SmartAlarm.shouldWake(wake - 12 * min, wake, 30, start, counts))
    }

    @Test fun movingBeforeTheWindowWaits() {
        val start = at(5, 23, 0)
        val wake = at(6, 7, 0)
        val minutes = ((wake - start) / min).toInt()
        val counts = MutableList(minutes) { 20 }
        assertFalse(SmartAlarm.shouldWake(wake - 45 * min, wake, 30, start, counts))
    }

    @Test fun movesFromBeforeTheWindowDontCount() {
        val start = at(5, 23, 0)
        val wake = at(6, 7, 0)
        val minutes = ((wake - start) / min).toInt()
        val counts = MutableList(minutes) { 0 }
        counts[minutes - 31] = 10 // the minute just before the window opened
        assertFalse(SmartAlarm.shouldWake(wake - 30 * min, wake, 30, start, counts))
    }

    @Test fun theWakeTimeAlwaysWakesYou() {
        assertTrue(SmartAlarm.shouldWake(at(6, 7, 0), at(6, 7, 0), 30, at(5, 23, 0), emptyList()))
        assertTrue(SmartAlarm.shouldWake(at(6, 7, 5), at(6, 7, 0), 0, at(5, 23, 0), emptyList()))
    }
}
