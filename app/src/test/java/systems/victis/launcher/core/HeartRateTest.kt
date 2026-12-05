package systems.victis.launcher.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HeartRateTest {
    @Test fun eightBitRate() {
        assertEquals(120, HeartRate.parse(HeartRate.hex("00 78")))
    }

    @Test fun sixteenBitRate() {
        assertEquals(150, HeartRate.parse(HeartRate.hex("01 96 00")))
        assertEquals(200, HeartRate.parse(HeartRate.hex("01 c8 00")))
    }

    @Test fun extraFieldsAfterTheRateAreIgnored() {
        // Sensor contact, energy expended and an RR interval after an 8-bit rate.
        assertEquals(64, HeartRate.parse(HeartRate.hex("1e 40 10 00 00 04")))
    }

    @Test fun nonsenseIsRefused() {
        assertNull(HeartRate.parse(null))
        assertNull(HeartRate.parse(byteArrayOf(0)))
        assertNull(HeartRate.parse(HeartRate.hex("01 96"))) // 16-bit flag, one byte
        assertNull(HeartRate.parse(HeartRate.hex("00 00"))) // 0 bpm: no contact
        assertNull(HeartRate.parse(HeartRate.hex("01 2c 01"))) // 300 bpm
        assertNull(HeartRate.hex("xyz"))
        assertNull(HeartRate.hex("123"))
    }

    @Test fun aSessionKeepsAverageAndHighest() {
        val t = 1_800_000_000_000L
        val s = HeartSession(t)
        s.add(t, 120); s.add(t + 100_000, 130); s.add(t + 200_000, 150); s.add(t + 300_000, 140)
        assertEquals(135, s.average)
        assertEquals(150, s.max)
        assertEquals(140, s.latest)
        assertEquals(5, s.minutes)
        assertTrue(s.worthSaving())
        assertEquals("$t 5 135 150", s.line())
    }

    @Test fun aShortSessionIsNotSaved() {
        val t = 1_800_000_000_000L
        val s = HeartSession(t)
        assertFalse(s.worthSaving())
        s.add(t, 100); s.add(t + 30_000, 100)
        assertFalse(s.worthSaving())
        s.add(t + 90_000, 400) // refused
        assertFalse(s.worthSaving())
    }
}
