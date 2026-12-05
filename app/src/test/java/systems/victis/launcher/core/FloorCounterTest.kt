package systems.victis.launcher.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FloorCounterTest {
    private val start = 1_800_000_000_000L
    /** hPa for a height in metres, the inverse of FloorCounter.altitude. */
    private fun hPa(m: Double) = (1013.25 * Math.pow(1 - m / 44_330.0, 5.255)).toFloat()

    /** Readings once a second, rising [metresPerSecond], for [seconds]. Returns floors counted. */
    private fun climb(c: FloorCounter, fromMs: Long, fromM: Double, metresPerSecond: Double, seconds: Int): Int {
        var floors = 0
        for (i in 0..seconds) floors += c.add(fromMs + i * 1000L, hPa(fromM + i * metresPerSecond))
        return floors
    }

    @Test fun altitudeMatchesTheFormula() {
        assertEquals(0f, FloorCounter.altitude(1013.25f), 0.01f)
        assertEquals(110.9f, FloorCounter.altitude(1000f), 0.5f)
    }

    @Test fun stairsCountAFloorEveryThreeMetres() {
        // Stairs: about 0.4 m a second, so 3 floors (9 m) in about 23 seconds.
        val floors = climb(FloorCounter(), start, 0.0, 0.4, 25)
        assertEquals(3, floors)
    }

    @Test fun aLiftIsNotStairs() {
        // A lift: 3 m a second.
        assertEquals(0, climb(FloorCounter(), start, 0.0, 3.0, 10))
    }

    @Test fun goingDownIsNeverCounted() {
        assertEquals(0, climb(FloorCounter(), start, 30.0, -0.4, 60))
    }

    @Test fun weatherIsNotStairs() {
        // Pressure falling a few hPa over hours reads as a slow rise: 0.01 m a second for an hour.
        assertEquals(0, climb(FloorCounter(), start, 0.0, 0.01, 3600))
    }

    @Test fun standingStillCountsNothing() {
        val c = FloorCounter()
        var floors = 0
        for (i in 0..600) floors += c.add(start + i * 1000L, 1013.25f + (if (i % 2 == 0) 0.02f else -0.02f))
        assertEquals(0, floors)
    }

    @Test fun brokenReadingsAreIgnored() {
        val c = FloorCounter()
        assertEquals(0, c.add(start, Float.NaN))
        assertEquals(0, c.add(start + 1000, 5f))
        assertEquals(0, c.add(start + 2000, 5000f))
        assertTrue(climb(c, start + 3000, 0.0, 0.4, 10) >= 1)
    }

    @Test fun aGapStartsAfresh() {
        val c = FloorCounter()
        c.add(start, hPa(0.0))
        // The sensor was off, and the next reading is 10 m up: unknown how, so not counted.
        assertEquals(0, c.add(start + 10 * 60_000L, hPa(10.0)))
    }

    @Test fun aLiftAfterSomeStairsIsNotCounted() {
        val c = FloorCounter()
        // Stairs to 11.7 m (3 floors and most of a fourth), then a lift 10 m further up.
        var floors = climb(c, start, 0.0, 0.4, 29)
        assertEquals(3, floors)
        for (i in 1..20) floors += c.add(start + 29_000L + i * 1000L, hPa(21.6))
        assertEquals(3, floors)
    }
}
