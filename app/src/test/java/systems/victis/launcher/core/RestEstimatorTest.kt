package systems.victis.launcher.core

import systems.victis.launcher.core.RestEstimator.ScreenEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class RestEstimatorTest {
    private val h = 3_600_000L
    private val min = 60_000L
    private val base = 1_800_000_000_000L

    @Test fun findsNightRest() {
        val ev = listOf(ScreenEvent(base, false), ScreenEvent(base + 7 * h, true))
        val r = RestEstimator.lastRest(ev, base + 8 * h)!!
        assertEquals(7 * 60L, r.minutes)
        assertEquals(0, r.briefWakes)
    }

    @Test fun briefWakeDoesNotSplitRest() {
        val ev = listOf(
            ScreenEvent(base, false),
            ScreenEvent(base + 3 * h, true), ScreenEvent(base + 3 * h + 1 * min, false),
            ScreenEvent(base + 7 * h, true),
        )
        val r = RestEstimator.lastRest(ev, base + 8 * h)!!
        assertEquals(7 * 60L, r.minutes)
        assertEquals(1, r.briefWakes)
    }

    @Test fun longWakeSplitsAndLongestWins() {
        val ev = listOf(
            ScreenEvent(base, false), ScreenEvent(base + 4 * h, true),
            ScreenEvent(base + 4 * h + 30 * min, false), ScreenEvent(base + 7 * h + 30 * min, true),
        )
        val r = RestEstimator.lastRest(ev, base + 8 * h)!!
        assertEquals(base, r.startMs)
        assertEquals(4 * 60L, r.minutes)
    }

    @Test fun shortStretchIsNotRest() {
        val ev = listOf(ScreenEvent(base, false), ScreenEvent(base + 2 * h, true))
        assertNull(RestEstimator.lastRest(ev, base + 3 * h))
    }

    @Test fun carriedPhoneIsNotRest() {
        val ev = listOf(ScreenEvent(base, false, 1000), ScreenEvent(base + 5 * h, true, 6000))
        assertNull(RestEstimator.lastRest(ev, base + 6 * h))
    }

    @Test fun fewStepsStillRest() {
        val ev = listOf(ScreenEvent(base, false, 1000), ScreenEvent(base + 8 * h, true, 1040))
        val r = RestEstimator.lastRest(ev, base + 9 * h)
        assertNotNull(r)
        assertEquals(40, r!!.stepsDuring)
    }

    @Test fun daytimeRestForNightShift() {
        val noon = base + 12 * h
        val ev = listOf(ScreenEvent(noon, false), ScreenEvent(noon + 6 * h, true))
        assertEquals(360L, RestEstimator.lastRest(ev, noon + 7 * h)!!.minutes)
    }

    @Test fun oldRestIgnored() {
        val ev = listOf(ScreenEvent(base, false), ScreenEvent(base + 7 * h, true))
        assertNull(RestEstimator.lastRest(ev, base + 40 * h))
    }

    @Test fun repeatsAndOrderDoNotMatter() {
        val ev = listOf(
            ScreenEvent(base + 7 * h, true), ScreenEvent(base, false), ScreenEvent(base + 10 * min, false),
        )
        assertEquals(7 * 60L, RestEstimator.lastRest(ev, base + 8 * h)!!.minutes)
    }

    @Test fun stillOffNowIsNotCountedYet() {
        val ev = listOf(ScreenEvent(base, false))
        assertNull(RestEstimator.lastRest(ev, base + 8 * h))
    }
}
