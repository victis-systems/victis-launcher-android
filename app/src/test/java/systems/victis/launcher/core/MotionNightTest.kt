package systems.victis.launcher.core

import org.junit.Assert.assertEquals
import org.junit.Test

class MotionNightTest {
    private val start = 1_800_000_000_000L

    /** Feeds [perMinute] moves in each minute of [pattern], at 5 readings a second. */
    private fun night(pattern: List<Int>): MotionNight {
        val n = MotionNight(start)
        n.add(start, 0f, 0f, 9.81f)
        pattern.forEachIndexed { minute, moves ->
            for (i in 0 until 300) {
                val t = start + minute * 60_000L + i * 200L
                val jolt = if (i < moves) 2f else 0f
                n.add(t, jolt, 0f, 9.81f)
            }
        }
        n.closeAt(start + pattern.size * 60_000L)
        return n
    }

    @Test fun stillPhoneIsAllStill() {
        val s = night(List(30) { 0 }).summary()
        assertEquals(30, s.totalMinutes)
        assertEquals(30, s.stillMinutes)
        assertEquals(0, s.settledAfter)
    }

    @Test fun classifiesLightAndRestless() {
        assertEquals('0', MotionNight.classify(0))
        assertEquals('1', MotionNight.classify(3))
        assertEquals('2', MotionNight.classify(20))
    }

    @Test fun settlingAndSpells() {
        val pattern = List(10) { 30 } + List(20) { 0 } + List(3) { 30 } + List(10) { 0 } + List(2) { 30 }
        val s = night(pattern).summary()
        assertEquals(10, s.settledAfter)
        assertEquals(2, s.restlessSpells)
        assertEquals(15, s.restlessMinutes)
    }

    @Test fun closeAtPadsQuietEnd() {
        val n = MotionNight(start)
        n.add(start, 0f, 0f, 9.81f)
        n.closeAt(start + 90 * 60_000L)
        assertEquals(90, n.minutes().length)
    }

    @Test fun restoreKeepsLetters() {
        val m = "0001222100"
        assertEquals(m, MotionNight.restore(start, m).minutes())
    }

    @Test fun clockJumpDuringBedModeDoesNotGrowTheNight() {
        // A reading stamped ten years on (the clock was changed in the night) must not ask for
        // five million minutes, and closing the night can't go past a day either.
        val n = MotionNight(start)
        n.add(start, 0f, 0f, 9.81f)
        n.add(start + 60_000L, 2f, 0f, 9.81f)
        n.add(start + 10L * 365 * 86_400_000L, 2f, 0f, 9.81f)
        n.closeAt(start + 10L * 365 * 86_400_000L)
        assertEquals(MotionNight.MAX_MINUTES, n.minutes().length)
    }

    @Test fun rollingOverCountsFromTheGyroscope() {
        val n = MotionNight(start)
        // Minute 0: lying still, tiny drift. Minute 1: rolling over, 0.5 rad/s for two seconds.
        for (i in 0 until 300) n.addRotation(start + i * 200L, 0.01f, 0.01f, 0f)
        for (i in 0 until 10) n.addRotation(start + 60_000L + i * 200L, 0.5f, 0f, 0.1f)
        n.closeAt(start + 2 * 60_000L)
        assertEquals(listOf(0, 10), n.counts)
    }
}
